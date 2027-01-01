"use strict";
(() => {
    const byId = id => document.getElementById(id);
    if (!byId("network")) return;
    const focus = byId("network").dataset.focus;
    const rows = [...byId("ledger").querySelectorAll("tbody tr")];
    const nodes = [];
    const map = byId("map");
    const svg = map.querySelector("svg");
    const flagged = byId("flagged");
    let selected = null;

    function node(column, key, id) {
        const items = rows.filter(row => row.dataset[key] === id);
        const alerts = items.filter(row => row.dataset.alert).length;
        const button = document.createElement("button");
        button.title = id;
        const label = document.createElement("b");
        label.textContent = id.length > 18 ? id.slice(0,9) + "…" + id.slice(-5) : id;
        const detail = document.createElement("span");
        detail.textContent = items.length + (items.length === 1 ? " txn" : " txns");
        if (alerts) {
            const badge = document.createElement("span");
            badge.className = "flagged";
            badge.textContent = " ◆ " + alerts;
            detail.append(badge);
        }
        button.append(label, detail);
        button.setAttribute("aria-label", id + ", " + items.length + " transactions, " + alerts + " alerts");
        byId(column).append(button);
        const entry = {button, items, key, id};
        nodes.push(entry);
        button.onclick = () => {
            selected = selected === entry ? null : entry;
            update();
        };
        return entry;
    }

    const origin = node("origin", "account", focus);
    const ids = key => [...new Set(rows.map(row => row.dataset[key]))].sort();
    const parties = ids("party").map(id => node("parties", "party", id));
    const peers = ids("account").filter(id => id !== focus).map(id => node("peers", "account", id));
    if (!peers.length) byId("peers").textContent = "No shared accounts";

    function shape(tag, attributes, parent = svg) {
        const element = document.createElementNS(svg.namespaceURI, tag);
        for (const [name, value] of Object.entries(attributes)) element.setAttribute(name, value);
        parent.append(element);
        return element;
    }

    const arrow = shape("marker", {id:"arrow", markerWidth:6, markerHeight:6, refX:5, refY:3, orient:"auto-start-reverse"});
    shape("path", {d:"M0 0 L6 3 L0 6 Z", fill:"var(--accent)", stroke:"none"}, arrow);
    const edges = [];
    for (const account of [origin, ...peers]) {
        for (const party of parties) {
            const items = account.items.filter(row => row.dataset.party === party.id);
            if (!items.length) continue;
            const path = shape("path", {stroke:"var(--accent)"});
            edges.push({account, party, items, path});
        }
    }

    function draw() {
        const area = map.getBoundingClientRect();
        for (const {account, party, path} of edges) {
            const a = account.button.getBoundingClientRect();
            const b = party.button.getBoundingClientRect();
            const x = (account === origin ? a.right : a.left) - area.left;
            const y = a.top + a.height * (parties.indexOf(party) + 1) / (parties.length + 1) - area.top;
            const end = (account === origin ? b.left : b.right) - area.left;
            const slot = account === origin ? 0.5 : (peers.indexOf(account) + 1) / (peers.length + 1);
            const bottom = b.top + b.height * slot - area.top;
            const mid = (x + end) / 2;
            path.setAttribute("d", "M" + x + " " + y + " C" + mid + " " + y + " " + mid + " " + bottom + " " + end + " " + bottom);
        }
    }

    // Sum decimal amounts as integer cents, including large database values.
    function total(items, flow) {
        const cents = items.filter(row => row.dataset.flow === flow)
            .reduce((sum, row) => sum + BigInt(row.dataset.amount.replace(".", "")), 0n);
        return (cents / 100n).toLocaleString("en-US") + "." + String(cents % 100n).padStart(2, "0");
    }

    function update() {
        for (const row of rows) {
            row.hidden = Boolean((selected && !selected.items.includes(row)) || (flagged.checked && !row.dataset.alert));
        }
        const visible = rows.filter(row => !row.hidden);
        for (const entry of nodes) {
            entry.button.setAttribute("aria-pressed", String(entry === selected));
            entry.button.classList.toggle("dim", entry !== selected && entry.items.every(row => row.hidden));
        }
        for (const {items, path, account} of edges) {
            const shown = items.filter(row => !row.hidden);
            path.style.opacity = !shown.length ? 0.07 : selected || account === origin ? 1 : 0.45;
            path.setAttribute("marker-start", shown.some(row => row.dataset.flow === "in") ? "url(#arrow)" : "none");
            path.setAttribute("marker-end", shown.some(row => row.dataset.flow === "out") ? "url(#arrow)" : "none");
        }
        byId("summary").textContent = (selected?.id || "All connections") + " · " + visible.length +
            " transactions · Account inflow " + total(visible, "in") + " · Outflow " + total(visible, "out");
        const link = byId("refocus");
        link.hidden = !peers.includes(selected);
        if (!link.hidden) {
            const url = new URL(location.href);
            url.searchParams.set("account", selected.id);
            link.href = url.href;
        }
    }

    byId("reset").onclick = () => {
        selected = null;
        flagged.checked = false;
        update();
    };
    flagged.onchange = update;
    new ResizeObserver(draw).observe(map);
    update();
})();
