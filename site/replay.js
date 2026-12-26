"use strict";

const steps = ["alert", "evidence", "report", "decision"];
const sessionKey = "transaction-monitor-replay-v1";
const byId = (id) => document.getElementById(id);
const money = new Intl.NumberFormat("en-CA", { style: "currency", currency: "CAD" });
const date = new Intl.DateTimeFormat("en-CA", { dateStyle: "medium", timeStyle: "short", timeZone: "UTC" });
let state = { step: 0, decision: "", note: "" };

function element(tag, text, className) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    if (className) node.className = className;
    return node;
}

function save() {
    sessionStorage.setItem(sessionKey, JSON.stringify(state));
}

function restore() {
    try {
        const stored = JSON.parse(sessionStorage.getItem(sessionKey));
        if (stored && Number.isInteger(stored.step) && stored.step >= 0 && stored.step < steps.length) {
            state = { step: stored.step, decision: stored.decision === "Escalated" || stored.decision === "Dismissed"
                ? stored.decision : "", note: typeof stored.note === "string" ? stored.note.slice(0, 300) : "" };
        }
    } catch {
        sessionStorage.removeItem(sessionKey);
    }
}

function timeline() {
    const events = [
        ["Alert opened", "The detector flagged the seeded payment."],
        ["Evidence reviewed", "Account activity and risk factors were displayed."],
        ["Saved draft opened", "The draft and its cited evidence were displayed."],
        ["Decision ready", "The analyst can escalate or dismiss the alert."],
    ];
    const entries = events.slice(0, state.step + 1);
    if (state.decision) entries.push([state.decision, state.note || "Decision recorded for this replay session."]);
    byId("timeline").replaceChildren(...entries.map(([title, detail]) => {
        const item = element("li");
        item.append(element("strong", title), element("span", detail));
        return item;
    }));
}

function show(step, moveFocus = true) {
    state.step = step;
    save();
    steps.forEach((key, index) => {
        byId(key).hidden = index !== step;
        const nav = byId("nav-" + key);
        if (index === step) nav.setAttribute("aria-current", "step");
        else nav.removeAttribute("aria-current");
    });
    byId("back").hidden = step === 0;
    byId("decision-form").hidden = Boolean(state.decision);
    byId("outcome").hidden = !state.decision;
    byId("disposition").textContent = state.decision;
    byId("decision-note").textContent = state.note;
    if (step === 3 && !state.decision) byId("note").value = state.note;
    if (moveFocus) byId(steps[step] + "-title").focus();
    timeline();
}

function showChart(caseFile) {
    const chart = byId("chart");
    const previous = [...caseFile.history].reverse();
    const all = [...previous, { amount: caseFile.amount, date: caseFile.occurredAt }];
    const maximum = Math.max(1, ...all.map((entry) => entry.amount));
    chart.setAttribute("aria-label", "Previous payments compared with the flagged " + money.format(caseFile.amount) + " payment");
    all.forEach((entry, index) => {
        const bar = element("span", undefined, index === all.length - 1 ? "bar subject" : "bar");
        bar.style.height = Math.max(4, entry.amount / maximum * 100) + "%";
        bar.title = date.format(new Date(entry.date)) + " UTC · " + money.format(entry.amount);
        chart.append(bar);
    });
}

function sourceIsFintrac(source) {
    try {
        const link = new URL(source);
        return link.protocol === "https:" && link.hostname === "fintrac-canafe.canada.ca";
    } catch {
        return false;
    }
}

function populate(caseFile) {
    byId("amount").textContent = money.format(caseFile.amount);
    byId("account").textContent = caseFile.account;
    byId("level").textContent = caseFile.level + " priority";
    byId("time").textContent = date.format(new Date(caseFile.occurredAt)) + " UTC";
    byId("score").textContent = caseFile.score + "/100";
    byId("detector").textContent = caseFile.detector;
    showChart(caseFile);
    byId("factors").replaceChildren(...caseFile.factors.map((factor) => {
        const card = element("div", undefined, "factor");
        card.append(element("p", factor.detail), element("strong", "+" + factor.points + " points"));
        return card;
    }));
    byId("model").textContent = "Recorded with " + caseFile.model + " on " + date.format(new Date(caseFile.recordedAt)) + " UTC.";
    byId("observations").replaceChildren(...caseFile.report.observations.map((item) => {
        const observation = element("li", item.fact + " ");
        observation.append(element("small", "[" + item.evidenceIds.join(", ") + "]"));
        return observation;
    }));
    byId("interpretation").textContent = caseFile.report.interpretation;
    byId("uncertainty").textContent = caseFile.report.uncertainty;
    byId("recommendation").textContent = caseFile.report.recommendation === "REVIEW"
        ? "Further human review" : "Insufficient evidence";
    byId("sources").replaceChildren(...caseFile.evidence.map((item) => {
        const source = element("div");
        const cited = caseFile.report.guidanceIds.includes(item.id) ? " (cited)" : "";
        source.append(element("h3", item.id + " · " + item.title + cited), element("p", item.detail));
        if (item.sourceUrl && sourceIsFintrac(item.sourceUrl)) {
            const link = element("a", "FINTRAC source · retrieved " + item.retrievedOn);
            link.href = item.sourceUrl;
            source.append(link);
        }
        return source;
    }));
    byId("tools").replaceChildren(...caseFile.toolEvents.map((event) =>
        element("li", event.tool + " · " + event.origin + " · " + event.outcome + " · " + event.elapsedMs + " ms")));
}

async function start() {
    try {
        const response = await fetch("case.json");
        if (!response.ok) throw new Error("Fixture unavailable");
        const caseFile = await response.json();
        populate(caseFile);
        restore();
        byId("loading").hidden = true;
        byId("layout").hidden = false;
        byId("reset").disabled = false;
        show(state.step, false);
    } catch {
        byId("loading").textContent = "The seeded case could not be loaded. Reload the page to try again.";
    }
}

byId("show-evidence").addEventListener("click", () => show(1));
byId("show-report").addEventListener("click", () => show(2));
byId("show-decision").addEventListener("click", () => show(3));
byId("back").addEventListener("click", () => show(Math.max(0, state.step - 1)));
byId("reset").addEventListener("click", () => {
    state = { step: 0, decision: "", note: "" };
    show(0);
    byId("show-evidence").focus();
});
byId("decision-form").addEventListener("submit", (event) => {
    event.preventDefault();
    const decision = event.submitter?.value;
    if (decision !== "Escalated" && decision !== "Dismissed") return;
    state.decision = decision;
    state.note = byId("note").value.trim();
    show(3, false);
});
start();
