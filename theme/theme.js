// Runs before stylesheets so the saved palette is in place before first paint.
(() => {
    const key = "monitor.appearance";
    const system = matchMedia("(prefers-color-scheme: dark)");
    const valid = mode => mode === "light" || mode === "dark";
    let choice;
    try { choice = localStorage.getItem(key); } catch { /* private browsing */ }
    function apply() {
        const mode = valid(choice) ? choice : system.matches ? "dark" : "light";
        document.documentElement.dataset.theme = mode;
        document.querySelectorAll("[data-mode]").forEach(button => {
            button.setAttribute("aria-pressed", String(button.dataset.mode === mode));
        });
    }
    apply();
    document.addEventListener("DOMContentLoaded", apply);
    document.addEventListener("click", event => {
        const button = event.target.closest("[data-mode]");
        if (!button || !valid(button.dataset.mode)) return;
        choice = button.dataset.mode;
        apply();
        try { localStorage.setItem(key, choice); } catch { /* keep the current page usable */ }
    });
    system.addEventListener("change", apply);
    window.addEventListener("storage", event => {
        if (event.key === key || event.key === null) {
            choice = event.newValue;
            apply();
        }
    });
    window.addEventListener("pageshow", event => {
        if (event.persisted) {
            try { choice = localStorage.getItem(key); } catch {}
            apply();
        }
    });
})();
