#!/usr/bin/env python3
"""US-8397 / #11467: authenticated gateway scenarios on the disposable platform.

Only the matching Compose project is supported. Fixtures and accelerated expiry
use its disposable databases. All business HTTP calls go through the real gateway;
person cookies and service tokens are issued by the real Identity service.
"""
import argparse
import base64
from datetime import datetime, timezone
from decimal import Decimal
from http.cookiejar import CookieJar
import json
from pathlib import Path
import secrets
import subprocess
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]
PREFIX = "market-real-e2e-"
CHECKS = []
CALLS = []
SCENARIO = "SETUP"
BASE = "http://127.0.0.1:18000"


def run(args, data=None):
    result = subprocess.run(args, input=data, text=True, capture_output=True, timeout=35)
    if result.returncode:
        raise RuntimeError(result.stderr[-1500:])
    return result.stdout.strip()


def sql(db, statement):
    if db in ("market", "course"):
        command = ["psql", "-U", "e2e", "-d", db, "-At", "-v", "ON_ERROR_STOP=1"]
        service = "postgres"
    else:
        command = ["mysql", "-uroot", "-plocal-e2e-only", "-N", "-s", db]
        service = "mysql"
    return run(["podman", "exec", "-i", PREFIX + service + "-1", *command], statement)


def check(label, actual, expected):
    ok = actual == expected
    CHECKS.append((SCENARIO, label, ok, str(actual), str(expected)))
    print(f"[{'PASS' if ok else 'FAIL'}] {SCENARIO}: {label}: {actual}", flush=True)
    if not ok:
        raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")


def wait(label, function, expected, seconds=150):
    deadline = time.monotonic() + seconds
    actual = None
    while time.monotonic() < deadline:
        try:
            actual = function()
        except (OSError, urllib.error.URLError) as error:
            actual = type(error).__name__
        if actual == expected:
            check(label, actual, expected)
            return
        time.sleep(1)
    check(label, actual, expected)


class Person:
    def __init__(self, role):
        self.id = str(uuid.uuid4())
        self.email = f"e2e-{self.id}@frc.utn.edu.ar"
        self.password = demo-unndgXbE0oWjCbyrtqp9
        self.role = role
        self.cookies = CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.cookies))


def health(service, port):
    try:
        body = run(["podman", "exec", PREFIX + "market-service-1", "wget", "-qO-", "-T", "3",
                    f"http://{service}:{port}/actuator/health"])
        return json.loads(body)["status"]
    except (RuntimeError, ValueError):
        return "STARTING"


def http(person, method, path, body=None, headers=None):
    headers = {"Content-Type": "application/json", **(headers or {})}
    request = urllib.request.Request(BASE + path, method=method, headers=headers,
                                    data=None if body is None else json.dumps(body).encode())
    opener = person.opener if person else urllib.request.build_opener()
    try:
        response = opener.open(request, timeout=20)
    except urllib.error.HTTPError as error:
        response = error
    raw = response.read().decode()
    try:
        result = json.loads(raw)
    except ValueError:
        result = raw[:1000]
    # Login/credentials and response cookies never enter the evidence.
    CALLS.append({"at": datetime.now(timezone.utc).isoformat(), "scenario": SCENARIO,
                  "role": person.role if person else "ANONYMOUS", "method": method,
                  "path": path, "status": response.code,
                  "request_id": response.headers.get("X-Request-Id"),
                  "response": "<authentication response omitted>" if "/auth/" in path else result})
    return response.code, result


def seed_identity(person):
    password_hash = run(["htpasswd", "-niBC", "4", "e2e"], person.password + "\n").split(":", 1)[1]
    sql("users", f"""INSERT INTO users
        (id, first_names, last_names, email, password_hash, role, account_status,
         email_verified, must_change_password, first_login, guided_tour_completed, created_at, updated_at)
        VALUES ('{person.id}', 'E2E', 'Auction', '{person.email}', '{password_hash}', '{person.role}',
                'ACTIVE', TRUE, FALSE, FALSE, TRUE, NOW(6), NOW(6));""")


def seed_clients(env):
    for service, scopes in {
        "market": ["course.enrollment.read", "course.parameters.read", "accounting.account.read"],
        "course": ["users.profile.read", "attempts.open.read", "llm.evaluation.pending.read"],
        "accounting": ["course.enrollment.read", "course.parameters.read"]
    }.items():
        client_id = sql("users", f"SELECT id FROM service_clients WHERE client_id='{service}-service' AND deleted_at IS NULL;")
        if not client_id:
            client_id = str(uuid.uuid4())
            secret = demo-kUFG3dsxRml9koraslu9OHY1Je51use
            hashed = run(["htpasswd", "-niBC", "4", "e2e"], secret + "\n").split(":", 1)[1]
            sql("users", f"""INSERT INTO service_clients (id, client_id, secret_hash, description, created_at)
                VALUES ('{client_id}', '{service}-service', '{hashed}', 'Disposable auction E2E', NOW(6));""")
        for scope in scopes:
            sql("users", f"INSERT IGNORE INTO service_client_scopes VALUES ('{client_id}', '{scope}');")


def fixture(professor, students):
    cohort, course = str(uuid.uuid4()), str(uuid.uuid4())
    sql("course", f"""INSERT INTO course_base (id, institution_id, name)
        SELECT '{course}', id, 'Auction platform E2E' FROM institution WHERE is_active LIMIT 1;
        INSERT INTO course_cohort (id, course_base_id, status, start_date, end_date)
        VALUES ('{cohort}', '{course}', 'ACTIVE', CURRENT_DATE - 1, CURRENT_DATE + 7);
        INSERT INTO course_cohort_professor (course_cohort_id, professor_id, role)
        VALUES ('{cohort}', '{professor.id}', 'PROFESSOR');""")
    for student in students:
        enrollment = str(uuid.uuid4())
        sql("course", f"""INSERT INTO enrollment
            (id, course_cohort_id, student_id, enrollment_type, status)
            VALUES ('{enrollment}', '{cohort}', '{student.id}', 'REGULAR', 'VALIDATED');""")
        sql("accounting", f"""INSERT INTO student_accounts
            (id, student_id, course_cohort_id, enrollment_id, total_balance, reserved_balance,
             current_lives, reserved_lives, total_lives_lost, is_active,
             created_user, last_updated_user, created_datetime, last_updated_datetime)
            VALUES ('{uuid.uuid4()}', '{student.id}', '{cohort}', '{enrollment}', 1000, 0, 3, 0, 0,
                    1, '{professor.id}', '{professor.id}', NOW(6), NOW(6));""")
    return cohort


def auction_path(cohort, auction=""):
    return f"/api/market/courses/{cohort}/auctions" + (f"/{auction}" if auction else "")


def state(auction):
    return sql("market", f"SELECT status FROM auctions WHERE id='{auction}';")


def expire(auction):
    # Simulate the elapsed auction time consistently: holds remain unexpired,
    # just inside the configured 24-hour margin. No balances or statuses change.
    sql("accounting", f"UPDATE coin_holds SET expires_at=UTC_TIMESTAMP(6)+INTERVAL 1439 MINUTE WHERE order_id='{auction}' AND order_type='AUCTION_BID' AND status='PENDING';")
    sql("market", f"UPDATE auction_bids SET hold_expires_at=LOCALTIMESTAMP+INTERVAL '1439 minutes' WHERE auction_id='{auction}' AND status IN ('ACTIVE','OUTBID'); UPDATE auctions SET ends_at=LOCALTIMESTAMP-INTERVAL '1 second' WHERE id='{auction}' AND status='OPEN';")


def verify_settlement(cohort, auction, students, amount, tie=False, winner_index=1, professor=None):
    wait("settlement reached CLOSED", lambda: state(auction), "CLOSED")
    extension_id = sql("market", f"SELECT id FROM outbox_events WHERE event_type='HOLD_EXPIRY_EXTEND_REQUESTED' AND payload::jsonb->'payload'->>'order_id'='{auction}' ORDER BY created_at DESC LIMIT 1;")
    check("hold extension command recorded", bool(extension_id), True)
    extension_id = str(uuid.UUID(extension_id))
    check("hold extension expiry uses ISO text", sql("market", f"SELECT jsonb_typeof(payload::jsonb->'payload'->'new_expires_at') FROM outbox_events WHERE id='{extension_id}';"), "string")
    wait("real Accounting accepted hold extension", lambda: sql("accounting", f"SELECT COUNT(*) FROM outbox_events WHERE event_type='HOLDS_EXPIRY_EXTENDED' AND CAST(payload AS CHAR) LIKE '%{extension_id}%';"), "1")
    check("hold extension was not rejected", sql("accounting", f"SELECT COUNT(*) FROM outbox_events WHERE event_type='HOLD_REJECTED' AND CAST(payload AS CHAR) LIKE '%{extension_id}%';"), "0")
    winner = sql("market", f"SELECT b.student_id FROM auctions a JOIN auction_bids b ON b.id=a.winner_bid_id WHERE a.id='{auction}';")
    if not tie:
        check("winner persisted", winner, students[winner_index].id)
    else:
        check("tie winner belongs to candidates", winner in [p.id for p in students[:2]], True)
    check("single persisted resolution", sql("market", f"SELECT COUNT(*) FROM auction_winner_resolutions WHERE auction_id='{auction}';"), "1")
    check("no unresolved settlement steps", sql("market", f"SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='{auction}' AND status<>'CONFIRMED';"), "0")
    check("exact settlement step count", sql("market", f"SELECT COUNT(*) FROM auction_settlement_steps WHERE auction_id='{auction}';"), str(2 + len(students) - 1))
    for person in students:
        is_winner = person.id == winner
        total = Decimal(1000 - amount if is_winner else 1000)
        row = sql("accounting", f"SELECT CONCAT(total_balance, ':', reserved_balance) FROM student_accounts WHERE student_id='{person.id}' AND course_cohort_id='{cohort}';")
        balance, reserved = map(Decimal, row.split(":"))
        check(f"{person.id} balance", balance, total)
        check(f"{person.id} reservations cleared", reserved, Decimal(0))
        for table, condition, label in [
            ("coins_ledgers", "AND r.movement_type='AUCTION_WIN_DEBIT'", "debit"),
            ("inventory_items", "", "item")
        ]:
            count = sql("accounting", f"SELECT COUNT(*) FROM {table} r JOIN student_accounts a ON a.id=r.account_id WHERE a.student_id='{person.id}' AND a.course_cohort_id='{cohort}' {condition};")
            check(f"{person.id} exactly one {label} for winner", count, "1" if is_winner else "0")
        if is_winner:
            snapshot = sql("accounting", f"SELECT CONCAT(i.catalog_item_id, ':', i.order_id, ':', i.max_charges, ':', i.remaining_uses) FROM inventory_items i JOIN student_accounts a ON a.id=i.account_id WHERE a.student_id='{person.id}' AND a.course_cohort_id='{cohort}';")
            check("delivered the frozen auction item snapshot", snapshot, f"tpl-shield-base:{auction}:2:2")
        status, result = http(person, "GET", auction_path(cohort, auction) + "/detail")
        check("student result HTTP", status, 200)
        check("student result outcome", result["result"]["outcome"], "WON" if is_winner else "LOST")
        if not is_winner:
            check("loser release confirmed", result["result"]["release_status"], "CONFIRMED")
            check("loser cannot see winner", "winner_student_id" in result["result"], False)
        if professor:
            for suffix in ("", "/items", "/coins-movements"):
                code, owner_data = http(person, "GET", f"/api/accounting/courses/{cohort}/accounts/me" + suffix)
                check("Accounting owner API " + (suffix or "balance"), code, 200)
                if not suffix:
                    check("owner API total agrees with ledger", Decimal(str(owner_data["total_balance"])), total)
                    check("owner API reserved agrees with holds", Decimal(str(owner_data["reserved_balance"])), Decimal(0))
                    check("owner API available agrees with ledger", Decimal(str(owner_data["available_balance"])), total)
    before = sql("market", f"SELECT row_to_json(r)::text FROM auction_winner_resolutions r WHERE auction_id='{auction}';")
    time.sleep(5)
    check("further job ticks preserve winner/draw", sql("market", f"SELECT row_to_json(r)::text FROM auction_winner_resolutions r WHERE auction_id='{auction}';"), before)


def verify_withdrawn_release(cohort, auction, person, hold_id):
    """Assert, against real Accounting and Market data, that a withdrawn student's hold was released once."""
    where = f"a.student_id='{person.id}' AND a.course_cohort_id='{cohort}'"
    wait("withdrawn hold released by real Accounting", lambda: sql("accounting", f"SELECT h.status FROM coin_holds h WHERE h.id='{hold_id}' AND h.order_id='{auction}';"), "RELEASED")
    check("withdrawn student has exactly one auction hold", sql("accounting", f"SELECT COUNT(*) FROM coin_holds h JOIN student_accounts a ON a.id=h.account_id WHERE {where} AND h.order_id='{auction}';"), "1")
    check("withdrawn student has no pending or committed hold", sql("accounting", f"SELECT COUNT(*) FROM coin_holds h JOIN student_accounts a ON a.id=h.account_id WHERE {where} AND h.status<>'RELEASED';"), "0")
    row = sql("accounting", f"SELECT CONCAT(total_balance, ':', reserved_balance) FROM student_accounts a WHERE {where};")
    balance, reserved = map(Decimal, row.split(":"))
    check("withdrawn student reservation back to zero", reserved, Decimal(0))
    check("withdrawn student balance untouched", balance, Decimal(1000))
    check("withdrawn student has no ledger movement", sql("accounting", f"SELECT COUNT(*) FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE {where};"), "0")
    check("withdrawn student has no inventory item", sql("accounting", f"SELECT COUNT(*) FROM inventory_items i JOIN student_accounts a ON a.id=i.account_id WHERE {where};"), "0")
    check("withdrawn student no debit", sql("accounting", f"SELECT COUNT(*) FROM coins_ledgers l JOIN student_accounts a ON a.id=l.account_id WHERE {where} AND l.movement_type='AUCTION_WIN_DEBIT';"), "0")
    wait("Market observed exactly one release of the withdrawn hold", lambda: sql("market", f"SELECT COUNT(*) FROM auction_hold_release_observations WHERE hold_id='{hold_id}';"), "1")
    check("Market sent no second release command for the withdrawn hold", sql("market", f"SELECT COUNT(*) FROM outbox_events WHERE event_type='HOLD_RELEASE_REQUESTED' AND payload::jsonb->'payload'->>'hold_id'='{hold_id}';"), "0")


def verify_no_charge_or_delivery(cohort, action):
    """Cancellation/archive fixtures must have neither ledger movements nor awarded items."""
    for table, outcome in (("coins_ledgers", "charge"), ("inventory_items", "deliver inventory")):
        count = sql("accounting", f"SELECT COUNT(*) FROM {table} r JOIN student_accounts a ON a.id=r.account_id WHERE a.course_cohort_id='{cohort}';")
        check(f"{action} did not {outcome}", count, "0")


def scenario(name, professor, students, outsider):
    global SCENARIO
    SCENARIO = name
    cohort = fixture(professor, students)
    mode = "BLIND" if name in ("BLIND", "TIE") else "VISIBLE"
    body = {"lot": {"template_id": "tpl-shield-base"}, "mode": mode,
            "duration_minutes": 60, "base_amount": 10}
    if mode == "VISIBLE":
        body.update(final_phase_minutes=5, min_increment=1)
    if name == "VISIBLE":
        check("anonymous rejected", http(None, "POST", auction_path(cohort), body)[0], 401)
        check("forged identity headers rejected", http(None, "POST", auction_path(cohort), body,
              {"X-Principal-Type": "user", "X-User-Id": professor.id, "X-User-Roles": "PROFESSOR"})[0], 401)
        check("student launch rejected", http(students[0], "POST", auction_path(cohort), body)[0], 403)
        check("unassigned professor rejected by real Cursos", http(outsider, "POST", auction_path(cohort), body)[0], 403)
    code, result = http(professor, "POST", auction_path(cohort), body)
    check("professor launch through gateway", code, 201)
    auction = str(uuid.UUID(result["id"]))
    check("auction OPEN", result["status"], "OPEN")
    if name == "VISIBLE":
        sql("market", "UPDATE item_base_templates SET default_charges=7 WHERE template_id='tpl-shield-base';")
        check("template changed after lot snapshot was frozen", sql("market", "SELECT default_charges FROM item_base_templates WHERE template_id='tpl-shield-base';"), "7")
    if name == "DESERTED":
        expire(auction)
        wait("deserted by real closure job", lambda: state(auction), "MARKED_DESERTED")
        check("no bids", sql("market", f"SELECT COUNT(*) FROM auction_bids WHERE auction_id='{auction}';"), "0")
        check("no resolution", sql("market", f"SELECT COUNT(*) FROM auction_winner_resolutions WHERE auction_id='{auction}';"), "0")
        check("no Accounting holds", sql("accounting", f"SELECT COUNT(*) FROM coin_holds h JOIN student_accounts a ON a.id=h.account_id WHERE a.course_cohort_id='{cohort}';"), "0")
        code, detail = http(professor, "GET", auction_path(cohort, auction) + "/detail")
        check("deserted consultable by id", code, 200)
        check("deserted result", detail["result"]["state"], "DESERTED")
        return
    for index, student in enumerate(students):
        amount = 20 if name == "TIE" else 20 + index * 10
        bid = {"amount": amount, "idempotency_key": str(uuid.uuid4())}
        code, result = http(student, "POST", auction_path(cohort, auction) + "/bids", bid)
        check("bid accepted through gateway", code, 202)
        if name == "DUPLICATES":
            code2, result2 = http(student, "POST", auction_path(cohort, auction) + "/bids", bid)
            check("duplicate request accepted", code2, 202)
            check("duplicate same attempt", result2["attempt_id"], result["attempt_id"])
        wait("hold confirmed by real Accounting", lambda: sql("market", f"SELECT status FROM auction_bid_attempts WHERE id={int(result['attempt_id'])};"), "CONFIRMED")
    if name == "VISIBLE":
        code, result = http(students[1], "POST", auction_path(cohort, auction) + "/bids",
                            {"amount": 40, "idempotency_key": str(uuid.uuid4())})
        check("visible improvement accepted", code, 202)
        wait("visible improvement confirmed", lambda: sql("market", f"SELECT status FROM auction_bid_attempts WHERE id={int(result['attempt_id'])};"), "CONFIRMED")
        code, own = http(students[1], "GET", auction_path(cohort, auction) + "/bids/mine")
        check("confirmed own bid consultable", code, 200)
        check("own bid has improved amount", Decimal(str(own["amount"])), Decimal(40))
    if name == "ARCHIVED":
        sql("course", f"UPDATE enrollment SET final_academic_status='APPROVED' WHERE course_cohort_id='{cohort}';")
        code, _ = http(professor, "POST", f"/api/course/course-cohorts/{cohort}/archive")
        check("real Cursos archives after Engine/LLM checks", code, 200)
        wait("real archive event cancels Market auction", lambda: state(auction), "CANCELLED")
        for student in students:
            wait("real archive clears Accounting reservation", lambda s=student: sql("accounting", f"SELECT CAST(reserved_balance AS CHAR) FROM student_accounts WHERE student_id='{s.id}' AND course_cohort_id='{cohort}';"), "0.00")
        verify_no_charge_or_delivery(cohort, "archive")
        return
    if name == "UNENROLLED":
        enrollment = sql("course", f"SELECT id FROM enrollment WHERE course_cohort_id='{cohort}' AND student_id='{students[1].id}';")
        code, _ = http(professor, "POST", f"/api/course/enrollments/{enrollment}/withdraw", {"reason": "Disposable auction integration test"})
        check("real Cursos withdrawal", code, 200)
        wait("withdrawal propagated to Market", lambda: sql("market", f"SELECT status FROM auction_bids WHERE auction_id='{auction}' AND student_id='{students[1].id}';"), "RELEASED")
        wait("Accounting account deactivated by real event", lambda: sql("accounting", f"SELECT is_active FROM student_accounts WHERE student_id='{students[1].id}' AND course_cohort_id='{cohort}';"), "0")
        withdrawn = students[1]
        hold_id = sql("market", f"SELECT hold_id FROM auction_bids WHERE auction_id='{auction}' AND student_id='{withdrawn.id}';")
        check("withdrawn bid kept its Accounting hold id", bool(hold_id), True)
        verify_withdrawn_release(cohort, auction, withdrawn, hold_id)
        expire(auction)
        verify_settlement(cohort, auction, students[:1], 20, winner_index=0, professor=professor)
        # Settlement of the remaining bidder must not touch the already released hold.
        verify_withdrawn_release(cohort, auction, withdrawn, hold_id)
        return
    if name == "FINAL":
        sql("market", f"UPDATE auctions SET ends_at=LOCALTIMESTAMP+INTERVAL '5 minutes 5 seconds' WHERE id='{auction}';")
        wait("real final-phase boundary reached", lambda: http(students[1], "GET", auction_path(cohort, auction) + "/detail")[1].get("in_final_phase"), True, 30)
        code, result = http(students[1], "POST", auction_path(cohort, auction) + "/bids",
                            {"amount": 40, "idempotency_key": str(uuid.uuid4())})
        check("existing bidder improves in final phase", code, 202)
        check("final phase hides bid", result["sealed_phase"], True)
        wait("final improvement hold confirmed", lambda: sql("market", f"SELECT status FROM auction_bid_attempts WHERE id={int(result['attempt_id'])};"), "CONFIRMED")
    if name == "CANCEL":
        code, current = http(professor, "GET", auction_path(cohort, auction))
        check("staff read", code, 200)
        code, result = http(professor, "POST", auction_path(cohort, auction) + "/cancel", {"version": current["version"]})
        check("professor cancels", code, 200)
        check("cancelled", result["status"], "CANCELLED")
        for student in students:
            wait("cancel releases reservation", lambda s=student: sql("accounting", f"SELECT CAST(reserved_balance AS CHAR) FROM student_accounts WHERE student_id='{s.id}' AND course_cohort_id='{cohort}';"), "0.00")
        verify_no_charge_or_delivery(cohort, "cancel")
        return
    expire(auction)
    verify_settlement(cohort, auction, students, 20 if name == "TIE" else 40 if name in ("VISIBLE", "FINAL") else 30, name == "TIE", professor=professor)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runtime", type=Path, required=True)
    parser.add_argument("--evidence", type=Path, required=True)
    parser.add_argument("--scenarios", default="DESERTED,VISIBLE,BLIND,FINAL,TIE,DUPLICATES,CANCEL,UNENROLLED")
    args = parser.parse_args()
    allowed = {"DESERTED", "VISIBLE", "BLIND", "FINAL", "TIE", "DUPLICATES", "CANCEL", "UNENROLLED", "ARCHIVED"}
    if not args.scenarios or not set(args.scenarios.split(",")).issubset(allowed):
        parser.error("Unknown or empty scenario selection")
    env = dict(line.split("=", 1) for line in (args.runtime / ".env").read_text().splitlines() if line and not line.startswith("#"))
    # These names are intentionally fixed: never aim fixture SQL at a shared server.
    for service in ("api-gateway", "users-service", "course-service", "accounting-service", "market-service"):
        image = json.loads(run(["podman", "inspect", PREFIX + service + "-1"]))[0]
        check(service + " container running", image["State"]["Running"], True)
    services = [("users-service", 8083), ("api-gateway", 8081), ("course-service", 8087),
                ("accounting-service", 8091), ("market-service", 8085)]
    if "ARCHIVED" in args.scenarios.split(","):
        services += [("engine-challenge-service", 8087), ("llm-service", 8087)]
    for service, port in services:
        wait(service + " real health", lambda s=service, p=port: health(s, p), "UP", 240)
    wait("real JWKS available through gateway", lambda: http(None, "GET", "/.well-known/jwks.json")[0], 200, 240)
    seed_clients(env)
    token_request = {"client_id": "market-service", "client_secret": env["E2E_MARKET_SECRET"],
                     "grant_type": "client_credentials", "audience": "course-service",
                     "scope": "course.enrollment.read"}
    code, token = http(None, "POST", "/api/users/public/auth/token", token_request)
    check("Identity issues scoped service token", code, 200)
    claims = json.loads(base64.urlsafe_b64decode(token["access_token"].split(".")[1] + "=="))
    check("service JWT audience", claims["aud"] in ("course-service", ["course-service"]), True)
    people = [Person("PROFESSOR"), Person("STUDENT"), Person("STUDENT"), Person("PROFESSOR")]
    for person in people:
        seed_identity(person)
        code, body = http(person, "POST", "/api/users/public/auth/login", {"email": person.email, "password": person.password})
        check("real Identity login " + person.role, code, 200)
        challenge = body.get("challenge_id") or body.get("challengeId")
        if challenge:
            # Read only this disposable user's generated mail, then exercise the real
            # verification endpoint. SMTP/Notifications delivery is outside this test.
            otp = sql("users", f"SELECT JSON_UNQUOTE(JSON_EXTRACT(payload,'$.payload.variables.code')) FROM outbox_events WHERE event_type='EMAIL_2FA' AND JSON_UNQUOTE(JSON_EXTRACT(payload,'$.payload.to'))='{person.email}' ORDER BY created_at DESC LIMIT 1;")
            code, _ = http(person, "POST", "/api/users/public/auth/2fa/verify", {"challenge_id": challenge, "code": otp})
            check("real Identity second-factor verification", code, 200)
        access = next((c.value for c in person.cookies if c.name == "fu_at"), None)
        check("Identity issued access cookie", bool(access), True)
        claims = json.loads(base64.urlsafe_b64decode(access.split(".")[1] + "=="))
        check("JWT subject matches fixture", claims["sub"], person.id)
    for name in args.scenarios.split(","):
        original_charges = int(sql("market", "SELECT default_charges FROM item_base_templates WHERE template_id='tpl-shield-base';"))
        try:
            scenario(name, people[0], people[1:3], people[3])
        except Exception as error:
            CHECKS.append((name, "scenario completed", False, str(error), "success"))
            print(f"[FAIL] {name}: {error}", flush=True)
        finally:
            sql("market", f"UPDATE item_base_templates SET default_charges={original_charges} WHERE template_id='tpl-shield-base';")
    return args


if __name__ == "__main__":
    arguments = None
    try:
        arguments = main()
    finally:
        # Preserve failed setup evidence as well; authentication material is excluded.
        import sys
        target = Path(sys.argv[sys.argv.index("--evidence") + 1])
        target.parent.mkdir(parents=True, exist_ok=True)
        passed = bool(CHECKS) and all(row[2] for row in CHECKS) and arguments is not None
        images = {}
        for service in ("api-gateway", "users-service", "course-service", "accounting-service", "market-service", "kafka", "engine-challenge-service", "llm-service"):
            try:
                info = json.loads(run(["podman", "inspect", PREFIX + service + "-1"]))[0]
                image = json.loads(run(["podman", "image", "inspect", info["Image"]]))[0]
                images[service] = {"id": info["Image"], "image": info.get("ImageName"),
                                   "digests": image.get("RepoDigests"), "labels": image.get("Labels")}
            except Exception as error:
                images[service] = {"error": str(error)}
        lines = ["# US-8397 / Task #11467 — Real local platform", "",
                 f"UTC: {datetime.now(timezone.utc).isoformat()}", "",
                 "Result: " + ("PASS" if passed else "FAIL"), "",
                 "Real Gateway, Identity, Cursos, Market, Accounting, Kafka, PostgreSQL and MySQL. "
                 "Business requests use Identity cookies through localhost:18000. "
                 "Fixtures use disposable SQL; auction expiry is accelerated with SQL. "
                 "2FA uses the code generated in the disposable Identity mail outbox; actual email delivery is omitted. "
                 "No browser UI, remote mesh or production deployment is claimed.", "",
                 "| Scenario | Check | Result | Actual | Expected |", "|---|---|---|---|---|"]
        for scenario_name, label, ok, actual, expected in CHECKS:
            clean = lambda s: str(s).replace("|", "\\|").replace("\n", " ")
            lines.append(f"| {scenario_name} | {clean(label)} | {'PASS' if ok else 'FAIL'} | {clean(actual)} | {clean(expected)} |")
        lines += ["", "## Runtime images", "", "```json", json.dumps(images, indent=2), "```",
                  "", "## HTTP evidence (no credentials/cookies)", "", "```json", json.dumps(CALLS, ensure_ascii=False, indent=2), "```", ""]
        target.write_text("\n".join(lines))
        print(f"Evidence: {target}", flush=True)
    raise SystemExit(0 if passed else 1)
