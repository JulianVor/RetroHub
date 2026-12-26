document.addEventListener("submit", async event => {
    const form = event.target;
    const row = form.closest(".episode");
    if (!row || !window.fetch || !window.URLSearchParams) return;
    event.preventDefault();
    const button = form.querySelector("button");
    if (button.disabled) return;

    const heard = button.value === "heard";
    const data = new URLSearchParams(new FormData(form));
    data.set("action", button.value);
    const message = row.querySelector("[role=status]");
    const count = row.closest("article").querySelector("[data-heard]") || document.querySelector("h1 + p [data-heard]");
    button.disabled = true;
    message.textContent = "";
    try {
        const response = await fetch("/podcasts", {
            method: "POST",
            headers: {"Content-Type": "application/x-www-form-urlencoded", "Accept": "application/json"},
            body: data.toString(),
            redirect: "error"
        });
        if (response.status !== 204) throw new Error();
        row.classList.remove("new", "resume", "done");
        row.classList.add(heard ? "done" : "new");
        row.querySelector("strong").textContent = heard ? "✓ Gehört" : "● Offen";
        button.value = heard ? "reset" : "heard";
        button.textContent = heard ? "Als offen" : "Als gehört";

        // Apply each confirmed change once, even if replies arrive out of order.
        const n = Number(count.dataset.heard) + (heard ? 1 : -1);
        const total = Number(count.dataset.total);
        count.dataset.heard = n;
        count.textContent = count.classList.contains("pill")
            ? n + " von " + total + " gehört"
            : n + " gehört · " + (total - n) + " offen";
    } catch {
        message.textContent = "Speichern nicht bestätigt. Bitte erneut versuchen oder Seite neu laden.";
    } finally {
        button.disabled = false;
    }
});
