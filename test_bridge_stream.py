"""Run with python -m unittest test_bridge_stream from the repository root."""
import os
import tempfile
import time
import unittest
from importlib import import_module
from itertools import count
from types import SimpleNamespace
from unittest.mock import Mock, patch


def user(text):
    return {"type": "CORTEX_STEP_TYPE_USER_INPUT", "userInput": {"userResponse": text}}


def generic(**render):
    return {"type": "CORTEX_STEP_TYPE_GENERIC",
            "generic": {"result": {"stepRenderInfo": {"hidden": True, **render}}}}


def plan(done):
    return generic(markdown="\n".join(
        f"- [{'x' if i < done else ' '}] task {i}" for i in range(4)
    ))


def artifact(name, title, timestamp=None, content=""):
    return {
        "type": "CORTEX_STEP_TYPE_CODE_ACTION",
        "codeAction": {
            "isArtifactFile": True,
            "actionResult": {"edit": {"absoluteUri": f"file:///test/{name}.md"}},
            "artifactMetadata": {"title": title, "updatedAt": timestamp},
        },
        "testContent": content,
    }


class StreamTests:
    @classmethod
    def setUpClass(cls):
        folder = tempfile.TemporaryDirectory()
        cls.addClassCleanup(folder.cleanup)
        with patch.dict(os.environ, BRIDGE_DATA_DIR=folder.name, ANTIGRAVITY_APP_DATA_DIR=folder.name,
                        BRIDGE_DISABLE_TITLE_TRANSLATION="1"):
            cls.bridge = import_module(cls.package + ".antigravity_bridge")

    def poll(self, *snapshots):
        """Drive the real poll loop, including the four idle ticks and final fetch."""
        bridge = self.bridge
        batches = []
        manager = Mock()
        manager._fetch_baseline_steps.return_value = 10
        session = SimpleNamespace(conv_id="test", attach_only=True, cancel_event=Mock())

        def emit(event):
            if event["type"] in {"plan_update", "focus_update", "artifact_update", "user_message", "error"}:
                batches[-1].append(event)

        def call(service, method, payload, timeout):
            if method == "GetCascadeTrajectorySteps":
                batches.append([])
                return {"steps": snapshots[min(len(batches), len(snapshots)) - 1]}
            state = "RUN_STATE_RUNNING" if len(batches) < len(snapshots) else "RUN_STATE_IDLE"
            return {"state": {"runState": state}}

        extract = bridge._extract_artifact_from_code_action

        def read_artifact(step, *args, **kwargs):
            item = extract(step, *args, **kwargs)
            item["content"] = step["testContent"]
            return item

        session.emit = emit
        session.cancel_event.is_set.return_value = False
        with (
            patch.object(bridge.LS_CLIENT, "call_json", side_effect=call),
            patch.object(bridge, "TITLE_TRANSLATOR"),
            patch.object(bridge, "time", wraps=time) as clock,
            patch.object(bridge, "_is_safe_preview_path", return_value=False),
            patch.object(bridge, "_extract_artifact_from_code_action", read_artifact),
        ):
            clock.sleep.return_value = None
            clock.time.side_effect = count(1000)
            bridge.StreamRunManager._drive_ls_run(manager, session)
        self.assertEqual(len(batches), len(snapshots) + 4)
        self.assertEqual(batches[-4:], [[], [], [], []])
        return batches[:-4]

    def test_latest_plan_and_focus_in_place_and_appended(self):
        tail = [user("go"), plan(1), generic(title="old"), plan(2), generic(title="new")]
        changed = tail[:3] + [plan(3), generic(title="revised")]
        batches = self.poll(tail, tail, changed, changed, changed + [plan(4)], tail[:3])
        self.assertEqual([len(b) for b in batches], [2, 0, 2, 0, 1, 0])
        plans = [e for batch in batches for e in batch if e["type"] == "plan_update"]
        self.assertEqual([(e["stepIndex"], sum(s["status"] == "done" for s in e["planSteps"]))
                          for e in plans], [(13, 2), (13, 3), (15, 4)])
        focus = [e for batch in batches for e in batch if e["type"] == "focus_update"]
        self.assertEqual([(e["stepIndex"], e["text"]) for e in focus], [(14, "new"), (14, "revised")])

    def test_identical_newer_steps_still_block_older_snapshots(self):
        tail = [user("go"), plan(1), generic(title="one")]
        newer = tail + [plan(1), generic(title="one")]
        stale = [user("go"), plan(2), generic(title="two")]
        batches = self.poll(tail, newer, stale, newer + [plan(3)])
        self.assertEqual([len(b) for b in batches], [2, 0, 0, 1])
        self.assertEqual(batches[-1][0]["stepIndex"], 15)

    def test_artifact_latest_per_file_and_stable_missing_time(self):
        tail = [user("go"), artifact("a", "old", "2025-01-01T00:00:00Z"),
                artifact("b", "untimed"), artifact("a", "latest", "2025-01-02T00:00:00Z")]
        changed = tail.copy()
        changed[2] = artifact("b", "untimed", content="updated")
        batches = self.poll(tail, tail, tail[:2], changed, changed)
        self.assertEqual([len(b) for b in batches], [2, 0, 0, 1, 0])
        self.assertCountEqual([e["artifactTitle"] for e in batches[0]], ["latest", "untimed"])
        self.assertEqual(batches[3][0]["artifactContent"], "updated")

    def test_flush_before_user_and_isolate_even_identical_turns(self):
        updates = [plan(1), plan(2), generic(title="working"), artifact("a", "doc")]
        tail = [user("first"), *updates, user("second"), *updates]
        next_turn = tail + [user("third")]
        batches = self.poll(tail, tail, next_turn, next_turn, next_turn + updates)
        kinds = ["plan_update", "focus_update", "artifact_update"]
        self.assertEqual([[e["type"] for e in batch] for batch in batches],
                         [kinds + ["user_message"] + kinds, [], ["user_message"], [], kinds])


class WindowsStreamTests(StreamTests, unittest.TestCase):
    package = "WinBridge"


class MacStreamTests(StreamTests, unittest.TestCase):
    package = "MacBridge"
