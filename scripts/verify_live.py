#!/usr/bin/env python3
"""Verify local roles, seeded scoring, a real model draft, and one analyst decision."""

import argparse
import base64
import http.cookiejar
from html.parser import HTMLParser
import json
import os
from pathlib import Path
import time
from urllib.error import HTTPError
from urllib.parse import urlencode, urlparse
from urllib.request import HTTPCookieProcessor, Request, build_opener


class FormParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.inputs = {}

    def handle_starttag(self, tag, attributes):
        item = dict(attributes)
        if tag == "input" and "name" in item:
            self.inputs[item["name"]] = item.get("value")


def field(document, name):
    parser = FormParser()
    parser.feed(document)
    if not parser.inputs.get(name):
        raise RuntimeError(f"The page did not contain form field {name}")
    return parser.inputs[name]


def csrf(document):
    return field(document, "_csrf")


class Web:
    def __init__(self, base_url):
        self.base_url = base_url.rstrip("/")
        self.opener = build_opener(HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def fetch(self, path, *, fields=None, body=None, headers=None, expect=200):
        headers = dict(headers or {})
        if fields is not None:
            body = urlencode(fields).encode()
            headers["Content-Type"] = "application/x-www-form-urlencoded"
        request = Request(self.base_url + path, data=body, headers=headers)
        try:
            response = self.opener.open(request, timeout=45)
        except HTTPError as exc:
            response = exc
        with response:
            document = response.read().decode()
            if response.status != expect:
                raise RuntimeError(f"{path}: expected HTTP {expect}, got {response.status}: {document[:400]}")
            return response.url, document


def basic(username, password):
    value = base64.b64encode(f"{username}:{password}".encode()).decode("ascii")
    return {"Authorization": "Basic " + value, "Content-Type": "application/json"}


def run(args):
    analyst_password = os.environ["APP_SECURITY_PASSWORD"]
    ingester_password = os.environ["APP_INGEST_PASSWORD"]
    browser = Web(args.url)
    analyst = os.getenv("APP_SECURITY_USERNAME", "analyst")
    raw = {
        "type": "PAYMENT", "amount": 125, "oldBalanceOrig": 1000, "newBalanceOrig": 875,
        "oldBalanceDest": 400, "newBalanceDest": 525, "externalId": "smoke-role-check",
    }
    payload = json.dumps(raw).encode()
    anonymous = Web(args.url)
    anonymous.fetch("/api/transactions", body=payload, headers={"Content-Type": "application/json"}, expect=401)
    anonymous.fetch("/api/transactions", body=payload, headers=basic(analyst, analyst_password), expect=403)
    ingest = basic(os.getenv("APP_INGEST_USERNAME", "ingest"), ingester_password)
    _, original = anonymous.fetch("/api/transactions", body=payload, headers=ingest, expect=201)
    _, duplicate = anonymous.fetch("/api/transactions", body=payload, headers=ingest, expect=201)
    if json.loads(original) != json.loads(duplicate):
        raise RuntimeError("Retry did not return the existing score")

    _, login = browser.fetch("/login")
    _, dashboard = browser.fetch("/login", fields={
        "username": analyst, "password": analyst_password, "_csrf": csrf(login),
    })
    path, detail = browser.fetch("/demo", fields={"_csrf": csrf(dashboard)})
    path = urlparse(path).path
    if "Why it was flagged" not in detail or "SYN-1042" not in detail:
        raise RuntimeError("Seeded case did not reach the analyst workspace")
    if args.local_html:
        Path(args.local_html).write_text(detail)

    started = time.monotonic()
    if not args.reuse_latest:
        _, detail = browser.fetch(path + "/investigations", fields={"_csrf": csrf(detail)})
    fixture = None
    while time.monotonic() - started < args.timeout:
        try:
            _, detail = browser.fetch(path)
        except TimeoutError:
            continue
        if "The local model did not return a verified draft" in detail:
            raise RuntimeError("Live model run failed validation. Inspect application logs and the tool audit.")
        if "Export synthetic replay fixture" in detail:
            _, data = browser.fetch(path + "/replay-fixture")
            fixture = json.loads(data)
            break
        time.sleep(2)
    if fixture is None:
        raise RuntimeError("Live model run exceeded the smoke-test timeout")

    evidence_ids = {item["id"] for item in fixture["evidence"]}
    if not any(event["origin"] == "MODEL" and event["outcome"] == "OK" for event in fixture["toolEvents"]) \
            or not fixture["report"]["observations"]:
        raise RuntimeError("No tool calls or evidence-backed observations were recorded")
    guidance_ids = {item["id"] for item in fixture["evidence"] if item.get("sourceUrl")}
    if not fixture["report"]["guidanceIds"] or not set(fixture["report"]["guidanceIds"]) <= guidance_ids:
        raise RuntimeError("Draft has no verified FINTRAC citation")
    for observation in fixture["report"]["observations"]:
        if not set(observation["evidenceIds"]) <= evidence_ids:
            raise RuntimeError("Draft has an unknown evidence ID")

    if args.fixture:
        Path(args.fixture).write_text(json.dumps(fixture, indent=2, ensure_ascii=False) + "\n")
    if args.local_html:
        Path(args.local_html).write_text(detail)

    if args.decision:
        _, audit = browser.fetch(path + "/status", fields={
            "status": "ESCALATED", "investigatorNote": "Confirm the reason for the unusual amount.",
            "investigationRunId": field(detail, "investigationRunId"), "draftDisposition": "ACCEPTED",
            "_csrf": csrf(detail),
        })
        if "ACCEPTED" not in audit or "Confirm the reason for the unusual amount." not in audit or "ESCALATED" not in audit:
            raise RuntimeError("Analyst decision was missing from the audit trail")
        if args.local_html:
            Path(args.local_html).write_text(audit)

    print(json.dumps({
        "alert": path, "model": fixture["model"],
        "toolCalls": [event["tool"] for event in fixture["toolEvents"]],
        "evidenceItems": len(fixture["evidence"]), "verificationWaitSeconds": round(time.monotonic() - started, 1),
        "decisionChecked": args.decision,
    }))


if __name__ == "__main__":
    arguments = argparse.ArgumentParser(description=__doc__)
    arguments.add_argument("--url", default="http://127.0.0.1:8080")
    arguments.add_argument("--timeout", type=int, default=250)
    arguments.add_argument("--reuse-latest", action="store_true", help="Wait for the existing run instead of starting another")
    arguments.add_argument("--fixture", help="Write only the synthetic replay payload")
    arguments.add_argument("--local-html", help="Save the rendered analyst workspace for diagnostics")
    arguments.add_argument("--decision", action="store_true", help="Escalate the seeded alert in this disposable database")
    run(arguments.parse_args())
