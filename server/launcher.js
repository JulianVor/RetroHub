const form = document.querySelector(".launcher form");
const list = form.querySelector("ol");
const message = form.querySelector("output");
const save = form.querySelector("[name=save]");
let dragged;

function refresh(changed = true) {
    let n = 0;
    for (const row of list.children) {
        const on = row.querySelector("[type=checkbox]").checked;
        row.querySelector("b").textContent = on ? ++n : "–";
        row.classList.toggle("hidden-app", !on);
        row.querySelector("[value^=up]").disabled = !row.previousElementSibling;
        row.querySelector("[value^=down]").disabled = !row.nextElementSibling;
    }
    save.disabled = !n;
    if (!n) message.textContent = "Wähle mindestens eine App aus.";
    else if (changed) message.textContent = "Noch nicht gespeichert.";
}

form.addEventListener("change", () => refresh());
form.addEventListener("click", event => {
    const button = event.target.closest("button");
    if (!button || button === save) return;
    event.preventDefault();
    if (button.name === "reset") {
        const rows = Array.from(list.children).sort((a,b) => a.dataset.app - b.dataset.app);
        for (const row of rows) {
            row.querySelector("[type=checkbox]").checked = true;
            list.append(row);
        }
    } else {
        const row = button.closest("li");
        if (button.value.startsWith("up")) row.previousElementSibling.before(row);
        else row.nextElementSibling.after(row);
    }
    refresh();
    button.focus({preventScroll:true});
});

for (const grip of list.querySelectorAll(".grip")) {
    grip.draggable = true;
    grip.addEventListener("dragstart", event => {
        dragged = grip.closest("li");
        event.dataTransfer.setData("text/plain", dragged.dataset.app);
        event.dataTransfer.effectAllowed = "move";
        dragged.classList.add("moving");
    });
    grip.addEventListener("dragend", () => {
        dragged.classList.remove("moving");
        dragged = null;
    });
}
list.addEventListener("dragover", event => {
    if (!dragged) return;
    event.preventDefault();
    event.dataTransfer.dropEffect = "move";
});
list.addEventListener("drop", event => {
    if (!dragged) return;
    event.preventDefault();
    const row = event.target.closest("li");
    if (!row || row === dragged) return;
    const rect = row.getBoundingClientRect();
    if (event.clientY < rect.top + rect.height / 2) row.before(dragged);
    else row.after(dragged);
    refresh();
});
refresh(false);
