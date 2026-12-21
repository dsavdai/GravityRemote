import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

from fcm_push import FcmPushManager, _post


class PushTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        env = patch.dict(os.environ, BRIDGE_FCM_SERVICE_ACCOUNT="", BRIDGE_FCM_GOOGLE_SERVICES="")
        env.start()
        self.addCleanup(env.stop)
        config = self.root / "fcm"
        config.mkdir()
        (config / "other.json").write_text(json.dumps(dict(type="service_account",
            project_id="demo", client_email="demo@example.org", private_key="fixture")))
        self.package = "com.gravityremote.app"
        clients = [dict(client_info=dict(mobilesdk_app_id=suffix + "app",
                        android_client_info=dict(package_name=self.package + suffix)),
                        api_key=[{"current_key": "public"}]) for suffix in ("", ".md3")]
        (config / "google-services.json").write_text(json.dumps(dict(
            project_info=dict(project_id="demo", project_number=42), client=clients)))
        self.push = FcmPushManager(self.root)
        self.device = dict(packageName=self.package, deviceId="phone", token="one")
        self.push.register(self.device)

    def test_config_rotation_multiple_packages_and_disable(self):
        config = self.push.config()
        self.assertTrue(config["fcmConfigured"])
        self.assertNotIn("fixture", json.dumps(config))
        self.assertEqual(config["clientConfig"], dict(projectId="demo", projectNumber="42",
            apiKey="public", appIds={self.package: "app", self.package + ".md3": ".md3app"}))
        self.push.register(dict(self.device, token="two"))
        self.push.register(dict(self.device, token="three", packageName=self.package + ".md3"))
        self.assertEqual(set(FcmPushManager(self.root).devices), {"two", "three"})
        self.push.register(dict(self.device, token="two", enabled=False))
        self.assertEqual(set(FcmPushManager(self.root).devices), {"three"})

    def test_transitions_and_deduplication(self):
        def poll(mode, epoch=1, archived=False):
            self.push.observe({"c": dict(activityMode=mode, updatedAt=epoch, archived=archived,
                                         needsDecision=mode == "waiting")})
        poll("waiting")
        poll("running")
        poll("standby")
        poll("idle")
        poll("running")
        poll("idle", archived=True)
        self.assertTrue(self.push._queue.empty())
        poll("running")
        poll("waiting", 2)
        poll("waiting", 2)
        poll("running")
        poll("idle", 3)
        poll("running")
        poll("idle", 3)
        self.assertEqual(self.push._queue.get_nowait()[2], "c:task_decision:2")
        self.assertEqual(self.push._queue.get_nowait()[2], "c:task_completed:3")
        self.assertTrue(self.push._queue.empty())

    @patch("fcm_push._post")
    def test_delivery_and_token_expiry(self, post):
        self.push.access_token = lambda: "test"
        self.assertEqual(self.push.test({})["sent"], 1)
        message = json.loads(post.call_args.args[1])["message"]
        self.assertEqual(message["android"], dict(priority="HIGH", ttl="86400s"))
        self.assertEqual(message["data"]["type"], "task_test")
        post.side_effect = HTTPError("url", 404, "gone", {}, io.BytesIO())
        self.assertEqual(self.push.test({})["sent"], 0)
        self.assertFalse(FcmPushManager(self.root).devices)

    @patch("fcm_push._sign", return_value=b"signed")
    @patch("fcm_push._post", return_value=dict(access_token="test", expires_in=3600))
    def test_oauth_cache(self, post, sign):
        self.assertEqual(self.push.access_token(), self.push.access_token())
        post.assert_called_once()
        self.push._expires -= 3500
        self.push.access_token()
        self.assertEqual(post.call_count, 2)

    def test_explicit_idle_without_trajectory_and_sensitive_preview(self):
        self.push.observe({"c": {"activityMode": "running"}})
        self.push.observe({}, {"c": {"state": {"runState": "RUN_STATE_IDLE", "updateTime": "t"}}})
        event = self.push._queue.get_nowait()
        self.push._preview = lambda cid: "password: private"
        self.assertEqual(self.push._event(*event)["body"], "任务已执行完成，点按查看结果。")
        self.push._preview = lambda cid: "done " * 100
        self.assertEqual(len(self.push._event(*event)["body"]), 80)
        self.push.observe({"c": {"activityMode": "running"}})
        self.push.observe({})
        self.assertTrue(self.push._queue.empty())

    @patch.dict(os.environ, HTTPS_PROXY="http://127.0.0.1:7897")
    @patch("fcm_push.urllib.request.build_opener")
    def test_closed_proxy_retries_direct(self, opener):
        opener.return_value.open.side_effect = [ConnectionRefusedError(), io.BytesIO(b'{"ok": true}')]
        self.assertTrue(_post("https://oauth2.googleapis.com/token", b"", {})["ok"])
        self.assertEqual([call.args[0].proxies for call in opener.call_args_list],
                         [{"https": "http://127.0.0.1:7897"}, {}])
