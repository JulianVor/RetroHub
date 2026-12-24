"""Private desktop UI. Google calls run on a single worker, never on the Tk thread."""
import tkinter as tk
from tkinter import ttk, filedialog, messagebox
from queue import Queue
from threading import Thread
from datetime import datetime, timedelta

from .google import BERLIN, login


class Window:
    def __init__(self, root):
        self.root = root
        root.title("RetroHub  ·  Kalender und Aufgaben")
        root.geometry("890x520")
        root.minsize(680,410)
        root.configure(bg="#edf3fb")
        root.columnconfigure(0, weight=1)
        root.rowconfigure(2, weight=1)
        self.api = None
        self.week = 0
        self.busy = False
        self.sources = []
        self.entries = []
        self.queue = Queue()
        self.status = tk.StringVar(value="Google verbinden → Desktop-Clientdatei wählen → im Browser anmelden.")
        banner = tk.Frame(root,bg="#12355e",padx=20,pady=16)
        banner.grid(row=0,column=0,sticky="ew")
        tk.Label(banner,text="RetroHub    /    Kalender und Aufgaben",font=("Segoe UI",15,"bold"),
                 bg="#12355e",fg="white").pack(side="left")
        self.connect = ttk.Button(banner,text="Google verbinden",command=self.signin)
        self.connect.pack(side="right")
        bar = ttk.Frame(root,padding=10)
        bar.grid(row=1,column=0,sticky="ew")
        self.pick = ttk.Combobox(bar,state="disabled",width=35)
        self.pick.pack(side="left",fill="x",expand=True,padx=4)
        self.pick.bind("<<ComboboxSelected>>",lambda e:self.load(0))
        self.buttons = []
        for label, fn in [("‹ 7 Tage",lambda:self.load(self.week-1)),
                          ("Ab heute",lambda:self.load(0)),("7 Tage ›",lambda:self.load(self.week+1)),
                          ("Neu laden",self.reload),("Abhaken",self.done)]:
            button = ttk.Button(bar,text=label,command=fn,state="disabled")
            button.pack(side="left",padx=2)
            self.buttons.append(button)
        table = ttk.Frame(root)
        table.grid(row=2,column=0,sticky="nsew",padx=14)
        ttk.Style().configure("Treeview",rowheight=31,font=("Segoe UI",11))
        self.rows = ttk.Treeview(table,columns=("date","title"),show="headings",selectmode="browse")
        self.rows.column("date",width=210,stretch=False)
        self.rows.heading("date",text="Zeit / Fälligkeit",anchor="w")
        self.rows.heading("title",text="Eintrag",anchor="w")
        scroll = ttk.Scrollbar(table,command=self.rows.yview)
        scroll.pack(side="right",fill="y")
        self.rows.configure(yscrollcommand=scroll.set)
        self.rows.pack(fill="both",expand=True)
        self.welcome = tk.Label(table, text="Deine Woche und deine Aufgaben\n\n"
            "Wähle oben rechts „Google verbinden“.\n"
            "Du brauchst die JSON-Datei eines eigenen Google-Desktop-Clients.\n\n"
            "Kalender werden nur gelesen. Vor jedem Abhaken fragt RetroHub nach.\n"
            "Die Einträge bleiben in dieser Sitzung auf dem PC.",
            font=("Segoe UI",11),bg="white",fg="#12355e",justify="center")
        self.welcome.place(relx=.5,rely=.5,anchor="center")
        self.rows.bind("<<TreeviewSelect>>",lambda e:self.controls())
        tk.Label(root,textvariable=self.status,bg="#edf3fb",fg="#12355e",anchor="w",
                 font=("Segoe UI",10),wraplength=650).grid(row=3,column=0,sticky="ew",padx=16,pady=14)
        self.poll()

    def controls(self):
        ready = bool(self.sources) and not self.busy
        self.pick.configure(state="readonly" if ready else "disabled")
        self.connect.configure(state="disabled" if self.busy else "normal")
        calendar = ready and self.sources[self.pick.current()].kind=="Kalender"
        for i,b in enumerate(self.buttons):
            enabled = calendar if i<3 else ready if i==3 else ready and not calendar and self.rows.selection()
            b.configure(state="normal" if enabled else "disabled")

    def run(self, fn, ok, message, error):
        self.busy = True
        self.controls()
        self.status.set(message)
        def work():
            try:
                result = fn()
            except Exception:
                self.queue.put((None, error))
            else:
                self.queue.put((ok, result))
        Thread(target=work,daemon=True).start()

    def poll(self):
        if not self.queue.empty():
            ok, value = self.queue.get()
            self.busy = False
            if ok:
                ok(value)
            else:
                self.status.set(value)
            self.controls()
        self.root.after(100,self.poll)

    def signin(self):
        if self.api:
            self.api.session.close()
            self.api = None
            self.sources = []
            self.entries = []
            self.rows.delete(*self.rows.get_children())
            self.pick.set("")
            self.pick.configure(values=())
            self.connect.configure(text="Google verbinden")
            self.welcome.place(relx=.5,rely=.5,anchor="center")
            self.status.set("Lokale Sitzung beendet.")
            self.controls()
            return
        path = filedialog.askopenfilename(title="OAuth-Client für Desktop-App",filetypes=[("Google OAuth","*.json")])
        if path:
            def start():
                api = login(path)
                return api,api.sources()
            def opened(pair):
                self.api, sources = pair
                self.welcome.place_forget()
                self.connect.configure(text="Trennen")
                self.populate(sources)
            self.run(start,opened,"Bitte im Browser anmelden und die Zugriffe prüfen.",
                     "Anmeldung oder Listenabruf fehlgeschlagen. Desktop-Datei, APIs und Testnutzer prüfen.")

    def populate(self, sources):
        old = self.sources[self.pick.current()] if self.sources else None
        self.sources = sources
        self.pick.configure(values=[f"{n+1} · {s.kind} / {s.name}" for n,s in enumerate(sources)])
        if sources:
            self.pick.current(sources.index(old) if old in sources else 0)
            self.load(self.week if old in sources else 0)
        else:
            self.pick.set("")
            self.rows.delete(*self.rows.get_children())
            self.status.set("Keine Kalender oder Listen verfügbar. Bitte erneut anmelden.")

    def reload(self):
        self.run(self.api.sources,self.populate,"Lade Kalender und Listen …","Abruf fehlgeschlagen. Bitte erneut anmelden.")

    def load(self, week):
        self.week = week
        source = self.sources[self.pick.current()]
        self.rows.delete(*self.rows.get_children())
        self.entries = []
        def show(entries):
            self.entries = entries
            for n,item in enumerate(entries):
                self.rows.insert("", "end",iid=str(n),values=(item.when,item.title))
            if source.kind=="Tasks":
                self.status.set(f"{len(entries)} offene Aufgaben · Zum Abhaken eine Zeile auswählen.")
            else:
                day = datetime.now(BERLIN).date()+timedelta(days=week*7)
                self.status.set(f"{day:%d.%m.%Y} bis {day+timedelta(days=6):%d.%m.%Y} · Berliner Zeit · {len(entries)} Termine")
        self.run(lambda:self.api.load(source,week),show,"Lade Einträge …",
                 "Abruf fehlgeschlagen. Verbindung prüfen und bei abgelaufener Sitzung erneut anmelden.")

    def done(self):
        source = self.sources[self.pick.current()]
        item = self.entries[int(self.rows.selection()[0])]
        if messagebox.askyesno("Google Tasks",f"„{item.title}“ in „{source.name}“ bei Google als erledigt markieren?",default="no"):
            def refresh(_):
                self.load(0)
            self.rows.selection_remove(*self.rows.selection())
            self.run(lambda:self.api.complete(source,item),refresh,"Speichere bei Google …",
                     "Änderung unbestätigt. Bitte vor einem weiteren Versuch neu laden.")


if __name__ == "__main__":
    root = tk.Tk()
    Window(root)
    root.mainloop()
