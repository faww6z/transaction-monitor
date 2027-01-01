"use strict";

const one = selector => document.querySelector(selector);
const all = selector => [...document.querySelectorAll(selector)];
const toggle = one(".toggle");
const menu = open => {
    one("#rail").classList.toggle("open", open);
    toggle.setAttribute("aria-expanded", String(open));
};
toggle.onclick = () => menu(toggle.getAttribute("aria-expanded") !== "true");
one("main").addEventListener("click", () => menu(false));
if (!navigator.platform.includes("Mac")) one("kbd").textContent = "Ctrl K";
document.addEventListener("keydown", event => {
    if (event.key === "Escape") menu(false);
    if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        one(".search input").focus();
    }
});
for (const label of all(".tab,.risk,.pill,.signals span")) {
    if (label.textContent.includes("Seeded")) continue;
    label.textContent = label.textContent.toLowerCase().replaceAll("_", " ");
}
for (const form of all('form[action="/sample"]')) {
    form.onsubmit = () => {
        const button = form.querySelector("button");
        button.disabled = true;
        button.textContent = "Scoring payments…";
    };
}

for (const id of all(".identifier")) {
    const full = id.textContent;
    if (full.length > 18) {
        id.title = full;
        id.textContent = full.slice(0,8)+"…"+full.slice(-4);
    }
}
for (const time of all(".timestamp")) {
    const value = time.textContent;
    const date = new Date(value.replace(" ","T").replace(/Z$/, "")+"Z");
    if (Number.isNaN(date.valueOf())) continue;
    time.title = value;
    time.textContent = date.toLocaleString("en-GB", {day:"numeric", month:"short",year:"numeric",
        hour:"2-digit",minute:"2-digit",timeZone:"UTC"});
}
for (const table of all("table.responsive")) {
    const headings = [...table.querySelectorAll("th")];
    for (const row of table.tBodies[0].rows) {
        if (row.cells.length === headings.length) {
            [...row.cells].forEach((cell,i) => cell.dataset.heading = headings[i].textContent);
        }
    }
}
const statusSelect = one("#status");
if (statusSelect) {
    statusSelect.onchange = () => one("#note").required = statusSelect.value !== "UNDER_REVIEW";
    statusSelect.onchange();
}
function drawRing() {
    const items = all("[data-count]");
    const total = items.reduce((sum, item) => sum + Number(item.dataset.count), 0);
    if (!total) return;
    let angle = 0;
    const stops = [];
    for (const item of items) {
        const percent = item.dataset.count / total * 100;
        item.querySelector("small").textContent = percent.toFixed(1) + "%";
        if (!percent) continue;
        const color = getComputedStyle(item.querySelector(".dot"), "::before").backgroundColor;
        const gap = percent === 100 ? 0 : Math.min(.55, percent / 5);
        stops.push(color + " " + angle + "% " + (angle + percent - gap) + "%");
        angle += percent;
        stops.push("white " + (angle - gap) + "% " + angle + "%");
    }
    one(".ring").style.background = "conic-gradient(" + stops.join(",") + ")";
}

function setupChart(chart) {
    const data = all("#chart span").map(el => el.dataset);
    if (!data.length) {
        all("#period,.legend button").forEach(el => el.disabled = true);
        return;
    }
    const series = ["payments", "alerts"];
    const buttons = all(".legend button");
    const colors = ["#0a9279", "#d98e29"];
    const date = d => new Date(d.date + "T00:00:00Z").toLocaleDateString("en-US",
        {month:"short",day:"numeric",timeZone:"UTC"});
    const ns = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(ns,"svg");
    const tip = document.createElement("output");
    tip.hidden = true;
    chart.append(svg, tip);

    function draw() {
        svg.replaceChildren();
        tip.hidden = true;
        const rows = data.slice(-Number(one("#period").value));
        one("#range").textContent = rows[0].date+" – "+rows.at(-1).date;
        const width = chart.clientWidth - 54;
        const height = chart.clientHeight - 43;
        const visible = i => buttons[i].getAttribute("aria-pressed") === "true";
        const maximum = Math.max(1, ...rows.flatMap(d => series.map((key,i) => visible(i) ? +d[key] : 0)));
        const step = Math.ceil(maximum / 4);
        const x = i => 28 + width * i / (rows.length - 1);
        const y = n => 12 + height * (1 - n / (4 * step));
        function add(tag, attributes, parent = svg) {
            const node = document.createElementNS(ns,tag);
            for (const [key,value] of Object.entries(attributes)) node.setAttribute(key,value);
            parent.append(node);
            return node;
        }
        for (let i=0; i<=4; i++) {
            const top = y(i*step);
            add("line",{x1:x(0),x2:28+width,y1:top,y2:top,stroke:"#e1e9e5","stroke-width":1,"stroke-dasharray":"3 4"});
            add("text",{x:0,y:top+4}).textContent = i*step;
        }
        const intervals = Math.max(2, Math.min(6,Math.floor(width/70)));
        for (let j=0; j<=intervals; j++) {
            const i = Math.round((rows.length-1)*j/intervals);
            add("text",{x:x(i),y:height+37,"text-anchor":"middle"}).textContent = date(rows[i]);
        }
        series.forEach((key,index) => {
            if (!visible(index)) return;
            const line = rows.map((row,i) => (i ? "L" : "M")+x(i)+" "+y(+row[key])).join(" ");
            const color = colors[index];
            const id = "fill-"+key;
            const gradient = add("linearGradient",{id,x1:0,y1:0,x2:0,y2:1});
            add("stop",{offset:0,"stop-color":color,"stop-opacity":.18},gradient);
            add("stop",{offset:1,"stop-color":color,"stop-opacity":.01},gradient);
            add("path",{d:line+" V"+y(0)+" H28 Z",fill:"url(#"+id+")"});
            add("path",{d:line,fill:"none",stroke:color,"stroke-width":2.3});
        });
        const cursor = add("line",{y1:8,y2:y(0),stroke:"#879d94","stroke-width":1,"stroke-dasharray":"3 4",visibility:"hidden"});
        rows.forEach((row,i) => {
            const label = date(row)+"\nTransactions   "+row.payments+"\nAlerts   "+row.alerts;
            const dx = width / (rows.length-1);
            const target = add("rect",{x:x(i)-(i ? dx/2 : 0),y:0,width:i && i<rows.length-1 ? dx : dx/2,height:height+18,fill:"transparent",
                tabindex:0,role:"img","aria-label":label});
            target.onfocus = target.onpointerenter = () => {
                tip.textContent = label;
                tip.hidden = false;
                tip.style.left = Math.max(0,Math.min(chart.clientWidth-tip.offsetWidth,x(i)+8))+"px";
                cursor.setAttribute("x1",x(i));
                cursor.setAttribute("x2",x(i));
                cursor.setAttribute("visibility","visible");
            };
            target.onblur = target.onpointerleave = () => {
                tip.hidden = true;
                cursor.setAttribute("visibility","hidden");
            };
        });
    }
    buttons.forEach((button,i) => button.onclick = () => {
        if (buttons[1-i].getAttribute("aria-pressed") === "false") buttons[1-i].setAttribute("aria-pressed","true");
        button.setAttribute("aria-pressed",String(button.getAttribute("aria-pressed") !== "true"));
        draw();
    });
    one("#period").onchange = draw;
    new ResizeObserver(draw).observe(chart);
}

if (one("#chart")) {
    drawRing();
    setupChart(one("#chart"));
}
const bars = all(".activity [data-value]");
const peak = Math.max(1,...bars.map(bar => +bar.dataset.value));
bars.forEach((bar,i) => {
    bar.style.order = bar.tagName === "B" ? bars.length : bars.length-1-i;
    bar.style.height = (100*bar.dataset.value/peak)+"%";
    bar.title = bar.dataset.time+" · "+bar.dataset.value;
    bar.setAttribute("role","img");
    bar.setAttribute("aria-label",bar.title);
});

// Refresh only the investigation panel, preserving the analyst's unsaved notes.
async function refreshRun() {
    const link = one(".pending");
    if (!link) return;
    try {
        const response = await fetch(link.href);
        if (!response.ok || response.redirected) return;
        const next = new DOMParser().parseFromString(await response.text(),"text/html");
        const panel = next.querySelector(".grid>div:last-child>.panel");
        if (!panel) return;
        link.closest(".panel").replaceWith(panel);
        const draft = next.querySelector("#draft");
        if (draft && !one("#draft") && one("#note")) one("#note").after(draft.parentElement);
        if (one(".pending")) setTimeout(refreshRun,3000);
    } catch {
        link.textContent = "Check status manually";
    }
}
if (one(".pending")) setTimeout(refreshRun,3000);
