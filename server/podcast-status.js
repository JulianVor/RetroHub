function setStatus(row, heard) {
    const button = row.querySelector("button[name=action]");
    row.classList.remove("new", "resume", "done");
    row.classList.add(heard ? "done" : "new");
    row.querySelector("strong").textContent = heard ? "✓ Gehört" : "● Offen";
    row.querySelector("[role=status]").textContent = "";
    button.value = heard ? "reset" : "heard";
    button.textContent = heard ? "Als offen" : "Als gehört";
}

function setCount(count, n, total) {
    count.dataset.heard = n;
    count.dataset.total = total;
    count.textContent = count.classList.contains("pill")
        ? n + " von " + total + " gehört"
        : n + " gehört · " + (total - n) + " offen";
}

function postStatus(form, action, version) {
    const data = new URLSearchParams(new FormData(form));
    data.set("action", action);
    if (version) data.set("version", version);
    return fetch("/podcasts", {
        method: "POST",
        headers: {"Content-Type": "application/x-www-form-urlencoded", "Accept": "application/json"},
        body: data.toString(),
        redirect: "error"
    });
}

async function markThrough(form, article, count, message) {
    const response = await postStatus(form, "preview-through");
    if (!response.ok) throw new Error();
    const preview = await response.json();
    if (!preview.changed) {
        window.alert("Diese und alle älteren Folgen sind bereits als gehört markiert.");
        return;
    }
    const amount = preview.changed === 1 ? "1 Folge" : preview.changed + " Folgen";
    const warning = preview.started ? "\n\nGespeicherte Hörpositionen gehen dabei verloren (" + preview.started + ")." : "";
    if (!window.confirm("„" + preview.title + "“ und alle älteren Folgen dieses Podcasts, auch auf weiteren Seiten.\n\n" +
                        amount + " als gehört markieren?" + warning)) return;
    const saved = await postStatus(form, "heard-through", preview.version);
    if (saved.status === 409) {
        message.textContent = "Archiv oder Hörstand geändert. Bitte erneut prüfen.";
        return;
    }
    if (!saved.ok) throw new Error();
    const result = await saved.json();
    const done = new Set(result.ids);
    for (const row of article.querySelectorAll(".episode")) {
        if (done.has(row.querySelector("input[name=id]").value)) setStatus(row, true);
    }
    setCount(count, result.heard, result.total);
}

async function changeStatus(form, bulk) {
    const row = form.closest(".episode");
    const article = row.closest("article");
    const button = form.querySelector("button[name=action]");
    if (button.disabled || (bulk && article.querySelector(".episode button:disabled"))) return;
    const message = row.querySelector("[role=status]");
    const count = article.querySelector("[data-heard]") || document.querySelector("h1 + p [data-heard]");
    // Independent single changes can run together. A range needs a stable snapshot.
    const targets = bulk ? article.querySelectorAll(".episode button[name=action]") : [button];
    const rangeButtons = article.querySelectorAll(".through");
    for (const b of targets) b.disabled = true;
    for (const b of rangeButtons) b.disabled = true;
    message.textContent = "";
    try {
        if (bulk) {
            await markThrough(form, article, count, message);
            return;
        }
        const heard = button.value === "heard";
        const response = await postStatus(form, button.value);
        if (response.status !== 204) throw new Error();
        setStatus(row, heard);
        setCount(count, Number(count.dataset.heard) + (heard ? 1 : -1), Number(count.dataset.total));
    } catch {
        message.textContent = "Speichern nicht bestätigt. Bitte erneut versuchen oder Seite neu laden.";
    } finally {
        for (const b of targets) b.disabled = false;
        if (!article.querySelector(".episode button[name=action]:disabled")) {
            for (const b of rangeButtons) b.disabled = false;
        }
    }
}

if (window.fetch && window.URLSearchParams) {
    for (const form of document.querySelectorAll(".episode form")) {
        form.addEventListener("submit", event => {
            event.preventDefault();
            changeStatus(form, false);
        });
        const button = document.createElement("button");
        button.type = "button";
        button.className = "through";
        button.textContent = "Bis hierhin gehört";
        button.addEventListener("click", () => changeStatus(form, true));
        form.append(button);
    }
}
