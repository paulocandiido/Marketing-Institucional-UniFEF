"""Offline cases for the actual installer validator. No DNS queries or server access."""
import copy
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("public_dns", Path(__file__).resolve().parents[1] / "deployment/linux/validate-public-dns.py")
dns = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dns)


def response(record_type, values=()):
    return {"Status": 0, "TC": False, "Question": [{"name": dns.HOST + ".", "type": record_type}],
            "Answer": [{"name": dns.HOST + ".", "type": record_type, "data": value} for value in values]}


class PublicDnsTest(unittest.TestCase):
    def setUp(self):
        self.a, self.aaaa = response(1, [dns.IPV4]), response(28)

    def rejected(self, value):
        with self.assertRaises((ValueError, TypeError, AttributeError)):
            dns.validate(value, self.aaaa)

    def test_accepts_only_confirmed_public_ipv4_without_ipv6(self):
        dns.validate(self.a, self.aaaa)

    def test_ignores_duplicate_transport_entries_but_not_additional_ips(self):
        dns.validate(response(1, [dns.IPV4, dns.IPV4]), self.aaaa)
        self.rejected(response(1, [dns.IPV4, "192.0.2.1"]))

    def test_rejects_local_hosts_entry(self):
        self.rejected(response(1, ["127.0.1.1"]))

    def test_rejects_wrong_address(self):
        self.rejected(response(1, ["192.0.2.1"]))

    def test_rejects_empty_or_missing_answer(self):
        self.rejected(response(1))
        value = copy.deepcopy(self.a); del value["Answer"]; self.rejected(value)

    def test_rejects_nxdomain_servfail_and_malformed_status(self):
        for status in [2, 3, False, "0", None]:
            value = copy.deepcopy(self.a); value["Status"] = status; self.rejected(value)

    def test_rejects_truncation_or_missing_flag(self):
        value = copy.deepcopy(self.a); value["TC"] = True; self.rejected(value)
        del value["TC"]; self.rejected(value)

    def test_rejects_wrong_question_name_or_type(self):
        value = copy.deepcopy(self.a); value["Question"][0]["name"] = "other.example.org"; self.rejected(value)
        value = copy.deepcopy(self.a); value["Question"][0]["type"] = 28; self.rejected(value)

    def test_rejects_unrelated_records_and_cname(self):
        value = copy.deepcopy(self.a); value["Answer"][0]["name"] = "other.example.org"; self.rejected(value)
        value = copy.deepcopy(self.a); value["Answer"][0]["type"] = 5; self.rejected(value)

    def test_rejects_malformed_answers_and_wrong_ip_family(self):
        for value in [[], None, {"Status": 0}, "not-json"]:
            self.rejected(value)
        self.rejected(response(1, ["not-an-ip"]))
        self.rejected(response(1, ["2001:db8::1"]))

    def test_rejects_public_ipv6_that_has_not_been_verified(self):
        with self.assertRaises(ValueError):
            dns.validate(self.a, response(28, ["2001:db8::1"]))


if __name__ == "__main__":
    unittest.main()
