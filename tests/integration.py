"""Run against a fresh, standalone Docker Compose stack. Uses only Python 3 stdlib."""
import base64
import concurrent.futures
import json
import os
import time
import urllib.request
from urllib.error import HTTPError, URLError
from uuid import uuid4


BASE = 'http://127.0.0.1:8082'
USER = 'analyst'


def call(path, body=None, key=None, expected=200, user=USER, password=None):
    password = password or os.getenv("DEMO_PASSWORD", "demo1234")
    auth = base64.b64encode(f"{user}:{password}".encode()).decode()
    req = urllib.request.Request(BASE + path, headers={
        "Content-Type": "application/json", "Authorization": "Basic " + auth
    }, data=None if body is None else json.dumps(body).encode())
    if key:
        req.add_header("Idempotency-Key", str(key))
    try:
        response = urllib.request.urlopen(req, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        data = response.read()
        assert response.status == expected, (path, response.status, data)
        return json.loads(data) if expected == 200 else None


def ready():
    for _ in range(60):
        try:
            if call("/actuator/health")["status"] == "UP":
                return
        except (AssertionError, URLError, ConnectionError):
            pass
        time.sleep(1)
    raise RuntimeError("Application not ready")


def race(fn, count):
    with concurrent.futures.ThreadPoolExecutor(count) as pool:
        return list(pool.map(fn, range(count)))


ready()
path = "/api/checks/"
payment = dict(fromAccount="100001", toAccount="100002", amount=100000)
url = path + str(uuid4())
call(url, dict(payment, amount=-1), expected=400)
call(url, payment, expected=401, password="wrong")
copies = race(lambda _: call(url, payment), 6)
assert all(c["attempts"] == 1 and c["decision"] == "ALLOW" for c in copies)
call(url, dict(payment, amount=900), expected=409)
others = race(lambda _: call(path+str(uuid4()), payment), 5)
assert sorted((c["attempts"], c["decision"]) for c in others) == [
    (2, "ALLOW"), (3, "ALLOW"), (4, "REVIEW"), (5, "REVIEW"), (6, "BLOCK")]
queue = call("/api/checks?queue=true")
assert len(queue) == 2
case = path + queue[0]["id"]
review = dict(outcome="ALLOW", note="Confirmed via demo")
call(case+"/review", review, expected=403, user="arus", password=os.getenv("RISK_PASSWORD", "internal-demo"))
call(case+"/review", dict(review, note=" "), expected=400)
def resolve(_):
    try:
        return call(case+"/review", review)["decision"]
    except AssertionError as error:
        if error.args[0][1] == 409:
            return "CONFLICT"
        raise
assert sorted(race(resolve, 2)) == ["ALLOW", "CONFLICT"]
replay = call(case, payment)
assert replay["decision"] == "ALLOW" and replay["analyst"] == "analyst" and replay["note"] == review["note"]
assert len(call("/api/checks?queue=true")) == 1
print("Waspada OK: velocity, replay, queue, role isolation, concurrent review and audit")
