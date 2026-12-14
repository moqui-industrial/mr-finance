import io
import sys
import unittest
from unittest.mock import patch, Mock

import mobile


class PairCodeTest(unittest.TestCase):
    def invite(self, paired=False, tty=True):
        vault = Mock()
        vault.load.return_value = dict(client="fixture", secret="fixture", device="phone" if paired else None)
        output = io.StringIO()
        output.isatty = lambda: tty
        with patch.object(sys, "argv", ["mobile.py", "invite", "--if-needed"]), \
                patch("mobile.Vault", return_value=vault), patch("mobile.client"), \
                patch("mobile.subprocess.check_output", return_value=b'{"Self":{"DNSName":"example.ts.net."}}'), \
                patch.object(sys, "stdout", output):
            mobile.main()
        return vault, output.getvalue()

    def test_restart(self):
        with patch("mobile.render", return_value="QR") as render:
            vault, output = self.invite()
            code = vault.save.call_args.args[0]["invite"]["code"]
            render.assert_called_once_with("https://example.ts.net:9443#" + code)
            self.assertIn("QR", output)
            paired, _ = self.invite(paired=True)
            paired.save.assert_not_called()
            render.assert_called_once()

    def test_no_terminal(self):
        with self.assertRaises(mobile.PlaidError):
            self.invite(tty=False)

    def test_manual_fallback(self):
        with patch("mobile.render", side_effect=OSError):
            vault, output = self.invite()
            self.assertIn("Paste invitation", output)
            self.assertIn(vault.save.call_args.args[0]["invite"]["code"], output)
