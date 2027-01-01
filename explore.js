const find = selector => document.querySelector(selector);
const date = new Intl.DateTimeFormat("en-GB", {dateStyle:"medium", timeStyle:"short", timeZone:"UTC"});
const amount = new Intl.NumberFormat("en-CA", {minimumFractionDigits:2});
const params = new URLSearchParams(location.search);

// Same ordering as NetworkController. The exported snapshot is newest first.
function top(rows, key, limit) {
    const groups = new Map();
    for (const t of rows) {
        const id = t[key];
        if (!groups.has(id)) groups.set(id, {id, parties:new Set(), cents:0});
        const group = groups.get(id);
        group.parties.add(t.party);
        group.cents += Math.round(Number(t.amount) * 100);
    }
    return [...groups.values()].sort((a,b) => b.parties.size - a.parties.size ||
        b.cents - a.cents || a.id.localeCompare(b.id)).slice(0,limit).map(group => group.id);
}

function connections(rows, focus, days, minimum) {
    const cutoff = Date.parse(rows.find(t => t.account === focus).time);
    find(".timestamp").textContent = date.format(cutoff);
    const eligible = rows.filter(t => Date.parse(t.time) <= cutoff &&
        Date.parse(t.time) >= cutoff - days * 86400000 && Number(t.amount) >= minimum);
    const parties = top(eligible.filter(t => t.account === focus), "party", 5);
    const shared = eligible.filter(t => parties.includes(t.party));
    const peers = top(shared.filter(t => t.account !== focus), "account", 4);
    const counts = new Map();
    return shared.filter(t => {
        const key = t.account + "/" + t.party;
        counts.set(key, (counts.get(key) || 0) + 1);
        return (t.account === focus || peers.includes(t.account)) && counts.get(key) <= 20;
    });
}

const headings = [...document.querySelectorAll("th")].map(th => th.textContent);
function addRow(t) {
    const row = find("tbody").insertRow();
    const incoming = t.type === "CASH_IN";
    Object.assign(row.dataset, {account:t.account, party:t.party, amount:t.amount, flow:incoming ? "in" : "out"});
    for (const value of [t.id, date.format(new Date(t.time)), t.account, incoming ? "← In" : "Out →",
        t.party, t.type, amount.format(t.amount)]) row.insertCell().textContent = value;
    const cell = row.insertCell();
    for (const cell of row.cells) cell.dataset.label = headings[cell.cellIndex];
    if (!t.alert) return;
    row.dataset.alert = t.alert;
    const button = document.createElement("button");
    button.className = "flagged";
    button.textContent = "#" + t.alert;
    button.setAttribute("aria-label", "Inspect alert " + t.alert);
    button.onclick = () => {
        find("#alert-title").textContent = "Alert #" + t.alert + " · Score " + t.score + "/100";
        find("#payment").textContent = t.account + " → " + t.party + " · " + amount.format(t.amount) +
            " · " + date.format(new Date(t.time)) + " UTC";
        find("#reason").textContent = t.evidence;
        find("dialog").showModal();
    };
    cell.append(button);
}

async function load() {
    const response = await fetch("activity.json");
    if (!response.ok) throw new Error("Snapshot unavailable");
    const rows = await response.json();
    const accounts = [...new Set(rows.map(t => t.account))].sort();
    const form = find(".network-filters").elements;
    for (const id of accounts) form.account.add(new Option(id, id));
    form.account.value = accounts.includes(params.get("account")) ? params.get("account") : "LAB:1044";
    form.days.value = params.get("days") === "7" ? "7" : "30";
    form.minimum.value = /^\d{1,17}(\.\d{1,2})?$/.test(params.get("minimum")) ? params.get("minimum") : "0";
    find(".network-filters button").disabled = false;
    const focus = form.account.value;
    const visible = connections(rows, focus, Number(form.days.value), Number(form.minimum.value));
    if (!visible.length) {
        find("#status").textContent = "No matching connections. Try a lower minimum or longer window.";
        find("#clear").hidden = false;
        return;
    }
    find("#network").dataset.focus = focus;
    visible.forEach(addRow);
    find("#results").hidden = false;
    await import("./network/network.js");
    find("#status").hidden = true;
}

load().catch(() => {
    find("#status").textContent = "The network could not load. Refresh the page to try again.";
    find("#results").hidden = true;
});
