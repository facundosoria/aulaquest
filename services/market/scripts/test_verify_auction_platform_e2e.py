"""Regression checks for cancellation/archive accounting assertions, without a stack."""
import importlib.util
import io
from contextlib import redirect_stdout
from pathlib import Path
from types import SimpleNamespace
import unittest
from unittest.mock import patch


SPEC = importlib.util.spec_from_file_location(
    "auction_platform_e2e", Path(__file__).with_name("verify-auction-platform-e2e.py")
)
VERIFY = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(VERIFY)
AUCTION_ID = "00000000-0000-4000-8000-000000000326"
COHORT = "cohort-e2e"


class CancelScenarioTest(unittest.TestCase):
    scenario = "CANCEL"

    def setUp(self):
        VERIFY.CHECKS.clear()
        VERIFY.CALLS.clear()

    def run_scenario(self, ledger_count=0, inventory_count=0):
        students = [SimpleNamespace(id="student-1"), SimpleNamespace(id="student-2")]
        statements = []

        def sql(db, statement):
            statements.append((db, statement))
            if statement.startswith("UPDATE"):
                return ""
            if "FROM auction_bid_attempts" in statement:
                return "CONFIRMED"
            if "reserved_balance" in statement:
                return "0.00"
            if "FROM coins_ledgers" in statement:
                return str(ledger_count)
            if "FROM inventory_items" in statement:
                return str(inventory_count)
            raise AssertionError("Unexpected SQL: " + statement)

        def http(person, method, path, body=None):
            if method == "POST" and path.endswith("/auctions"):
                return 201, {"id": AUCTION_ID, "status": "OPEN"}
            if method == "POST" and path.endswith("/bids"):
                return 202, {"attempt_id": 1}
            if method == "POST" and path.endswith("/cancel"):
                return 200, {"status": "CANCELLED"}
            if method == "POST" and path.endswith("/archive"):
                return 200, {}
            if method == "GET":
                return 200, {"version": 1}
            raise AssertionError(f"Unexpected HTTP: {method} {path}")

        with (
            patch.object(VERIFY, "fixture", return_value=COHORT),
            patch.object(VERIFY, "http", side_effect=http),
            patch.object(VERIFY, "sql", side_effect=sql),
            patch.object(VERIFY, "state", return_value="CANCELLED"),
            redirect_stdout(io.StringIO()),
        ):
            VERIFY.scenario(self.scenario, SimpleNamespace(id="professor"), students, None)
        return statements

    def test_accepts_no_charge_and_no_delivery(self):
        statements = self.run_scenario()
        for table in ("coins_ledgers", "inventory_items"):
            self.assertTrue(any(
                db == "accounting" and f"FROM {table}" in statement
                and f"a.course_cohort_id='{COHORT}'" in statement
                for db, statement in statements
            ), f"Missing cohort-scoped check for {table}")

    def test_rejects_a_charge_without_delivery(self):
        with self.assertRaisesRegex(AssertionError, "charge"):
            self.run_scenario(ledger_count=1)

    def test_rejects_delivery_without_a_charge(self):
        with self.assertRaisesRegex(AssertionError, "inventory"):
            self.run_scenario(inventory_count=1)
        self.assertFalse(VERIFY.CHECKS[-1][2])


class ArchivedScenarioTest(CancelScenarioTest):
    scenario = "ARCHIVED"


if __name__ == "__main__":
    unittest.main()
