"""Run with python -m unittest test_bridge_stream from the repository root."""
import io
import json
import os
import queue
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


def ask(status="WAITING", text="Choose"):
    return {
        "type": "CORTEX_STEP_TYPE_ASK_QUESTION", "status": "CORTEX_STEP_STATUS_" + status,
        "metadata": {"sourceTrajectoryStepInfo": {"trajectoryId": "trajectory", "stepIndex": 11}},
        "askQuestion": {"questions": [
            {"question": text, "options": [{"id": "one", "text": "First"}]},
            {"question": "More", "isMultiSelect": True,
             "options": [{"id": "a", "text": "A"}, {"id": "b", "text": "B"}]},
        ]},
    }


class StreamTests:
    @classmethod
    def setUpClass(cls):
        folder = tempfile.TemporaryDirectory()
        cls.addClassCleanup(folder.cleanup)
        with patch.dict(os.environ, BRIDGE_DATA_DIR=folder.name, ANTIGRAVITY_APP_DATA_DIR=folder.name,
                        BRIDGE_DISABLE_TITLE_TRANSLATION="1"):
            cls.bridge = import_module(cls.package + ".antigravity_bridge")

    def test_completion_preview(self):
        b = self.bridge
        with tempfile.TemporaryDirectory() as folder, patch.object(
            b, "_safe_brain_subpath", return_value=b.Path(folder)
        ), patch.object(b, "PREVIEW_CACHE", b.ConversationPreviewCache()):
            path = b.Path(folder) / "transcript.jsonl"
            path.write_text(json.dumps(dict(type="PLANNER_RESPONSE",
                content="# **完成** [报告](url) `通过` " + "好" * 180)))
            row = {"id": "chat"}
            b.enrich_conversation_preview(row)
            reply = row["state"]["lastReplyPreview"]
            self.assertEqual(reply, "完成 报告 通过 " + "好" * 150 + "…")
            data = b.PUSH._event("chat", "task_completed", "key", {"title": "检查"})
            self.assertEqual(data["replyPreview"], reply)
            self.assertEqual(data["taskTitle"], "检查")
            with path.open("a") as log:
                log.write("\n" + json.dumps(dict(type="USER_INPUT", content="next")))
            self.assertIsNone(b._push_preview("chat"))

    def test_helium_catalog_routing_and_history(self):
        b = self.bridge
        with patch.object(b.threading.Thread, "start"), patch.object(b.StudioEngine, "_load_disk_caches"):
            studio = b.StudioEngine(SimpleNamespace(is_online=False))
        levels = {"low": 558, "medium": 557, "high": 556, "xhigh": 559}
        configs = [
            {"modelId": f"gemini-helium-{level}", "label": f"Gemini Helium ({level})",
             "modelOrAlias": {"model": f"MODEL_PLACEHOLDER_M{number}"}}
            for level, number in levels.items()
        ]
        data = {"clientModelConfigs": configs}
        status = {"userStatus": {"cascadeModelConfigData": data}}
        self.assertEqual("gemini", b.detect_model_camp("Helium"))
        self.assertEqual("gemini", b.quota_group_kind({"id": "helium"}))
        with patch.object(b, "_PLACEHOLDER_TO_MODEL_ID", {}), patch.object(b, "STUDIO", studio), \
                patch.object(b.LS_CLIENT, "call_raw", return_value=(200, b"")) as send:
            for grouped in ({}, {"gemini-helium": {"displayName": "Gemini Helium"}}):
                data["groupedModels"] = grouped
                studio._update_model_catalog_from_user_status(status)
                group, = studio.get_model_catalog()["groups"]
                self.assertEqual("gemini-4-helium", group["id"])
                self.assertEqual("Gemini 4 Helium", group["displayName"])
                self.assertEqual(list(levels), group["supportedEfforts"])
            manager = b.StreamRunManager()
            for level, number in levels.items():
                alias = {"model": f"MODEL_PLACEHOLDER_M{number}"}
                app_id = f"gemini-4-helium-{level}"
                for key in (app_id, f"gemini-helium-{level}", f"Gemini Helium ({level})", f"helium-{level}"):
                    self.assertEqual(alias, studio.resolve_model_or_alias(key))
                self.assertTrue(manager._send_ls_user_message("test", "hello", app_id)[0])
                payload = json.loads(send.call_args.args[2])
                self.assertEqual(alias, payload["cascadeConfig"]["plannerConfig"]["requestedModel"])
                history = [{"metadata": {"generatorModel": alias["model"]}}]
                active = b.detect_conversation_active_model(history, studio.get_model_map_copy())
                self.assertEqual("gemini-4-helium", active["activeModel"])
                self.assertEqual("Gemini 4 Helium", active["activeModelLabel"])
                self.assertEqual(level, active["activeEffort"])
            mixed = [
                {"metadata": {"generatorModel": "gemini-4-neon-high"}},
                {"metadata": {"generatorModel": "gemini-4-hydrogen-high"}},
                {"metadata": {"requestedModel": {"model": "gemini-helium-low"}}},
            ]
            active = b.detect_conversation_active_model(mixed)
            self.assertEqual("gemini-4-helium", active["activeModel"])
            self.assertEqual("low", active["activeEffort"])
            self.assertEqual("Gemini 4 Helium", b._orchestrator_step_label("gemini-helium-low", {}))
            configs[-1]["disabled"] = True
            studio._update_model_catalog_from_user_status(status)
            send.reset_mock()
            self.assertFalse(manager._send_ls_user_message("test", "hello", "gemini-4-helium-xhigh")[0])
            send.assert_not_called()

    def test_codex_quota_protocol_and_cache(self):
        bridge = self.bridge
        limits = {"planType": "team",
                  "primary": {"windowDurationMins": 300, "usedPercent": 25, "resetsAt": 4102444800},
                  "secondary": {"windowDurationMins": 10080, "usedPercent": 120}}
        messages = [{"id": 1, "result": {}}, {"method": "notice"},
                    {"id": 2, "result": {"rateLimitsByLimitId": {"codex": limits}}}]
        proc = Mock(stdout=io.StringIO("\n".join(map(json.dumps, messages))), stdin=Mock())
        proc.poll.return_value = None
        with patch.object(bridge, "_codex_executable", return_value="codex"), \
                patch.object(bridge.subprocess, "Popen", return_value=proc) as start:
            group = bridge._fetch_codex_cli_quota_group(force=True)
            self.assertEqual("codex_cli", group["id"])
            self.assertEqual("Codex CLI · Team 订阅", group["description"])
            self.assertEqual(0.75, group["fiveHour"]["remaining"])
            self.assertEqual("2100-01-01T00:00:00Z", group["fiveHour"]["resetAt"])
            self.assertEqual(0, group["weekly"]["remaining"])
            self.assertEqual("low", group["paceStatus"])
            self.assertIs(group, bridge._fetch_codex_cli_quota_group())
            start.assert_called_once()
            proc.terminate.assert_called_once()
            sent = "".join(call.args[0] for call in proc.stdin.write.call_args_list)
            self.assertEqual(["initialize", "initialized", "account/rateLimits/read"],
                             [json.loads(line)["method"] for line in sent.splitlines()])
            with patch.object(bridge, "_read_codex_limits", return_value={"rateLimits": limits}) as read:
                self.assertEqual(group, bridge._fetch_codex_cli_quota_group(force=True))
                read.assert_called_once()

    def test_codex_unavailable(self):
        bridge = self.bridge
        with patch.object(bridge, "_codex_executable", return_value=None):
            self.assertIsNone(bridge._fetch_codex_cli_quota_group(force=True))
        with patch.object(bridge, "_codex_executable", return_value="codex"), \
                patch.object(bridge, "_read_codex_limits", side_effect=[None, OSError(), queue.Empty()]):
            for _ in range(3):
                self.assertIsNone(bridge._fetch_codex_cli_quota_group(force=True))

    def poll(self, *snapshots):
        """Drive the real poll loop, including the four idle ticks and final fetch."""
        bridge = self.bridge
        batches = []
        manager = Mock()
        manager._fetch_baseline_steps.return_value = 10
        session = SimpleNamespace(conv_id="test", attach_only=True, cancel_event=Mock())

        def emit(event):
            if "askQuestion" in event or event["type"] in {"plan_update", "focus_update", "artifact_update", "user_message", "error"}:
                batches[-1].append(event)

        def call(service, method, payload, timeout):
            if method == "GetCascadeTrajectorySteps":
                if len(batches) >= len(snapshots) + 5:
                    raise AssertionError("poll did not terminate")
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

    def test_question_history(self):
        for status, state in [("WAITING", "waiting"), ("RUNNING", "waiting"),
                              ("DONE", "answered"), ("CANCELED", "cancelled")]:
            step = ask(status)
            if state == "answered":
                step["askQuestion"]["questions"][0]["selectedOptionIds"] = ["one"]
            msg = self.bridge.parse_trajectory_steps_to_messages("test", [user("go"), step])[-1]
            tool = msg["toolCalls"][0]
            snapshot = tool["askQuestion"]
            self.assertEqual(snapshot["status"], state)
            self.assertEqual(snapshot["trajectoryId"], "trajectory")
            self.assertTrue(snapshot["questions"][1]["isMultiSelect"])
            if state == "waiting":
                self.assertEqual(tool["verb"], "等待你回答")
            if state == "answered":
                self.assertEqual(snapshot["answers"][0]["selectedOptionIds"], ["one"])

    def test_inline_question_replaces_slot_without_changing_counts(self):
        planner = {"type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE", "status": "CORTEX_STEP_STATUS_DONE",
                   "plannerResponse": {"thinking": "thinking", "toolCalls": [{"id": "slot", "name": "ask_question"}]}}
        steps = [user("go"), planner]
        parse = self.bridge.parse_trajectory_steps_to_messages
        before = parse("test", steps, is_running=True)[-1]
        after = parse("test", steps + [ask()], is_running=True)[-1]
        for key in ("content", "thinking", "toolCalls", "timelineSegments"):
            self.assertEqual(len(before[key]), len(after[key]))
        self.assertNotIn("askQuestion", before["toolCalls"][-1])
        tool = after["toolCalls"][-1]
        self.assertEqual(tool, after["timelineSegments"][-1]["tool"])
        self.assertEqual(tool["askQuestion"]["status"], "waiting")
        event = self.poll(steps, steps + [ask()], steps + [ask("DONE")])[1][0]
        self.assertEqual(event["stepIndex"], event["askQuestion"]["stepIndex"])
        self.assertEqual(event["askQuestion"]["questions"], tool["askQuestion"]["questions"])

    def test_question_snapshot_replay(self):
        first = [user("go"), ask()]
        changed = [user("go"), ask(text="Updated")]
        done = [user("go"), ask("DONE")]
        batches = self.poll(first, first, changed, done, first, done + [ask()], changed, done + [ask("DONE")])
        self.assertEqual([len(b) for b in batches], [1, 0, 1, 1, 0, 1, 0, 1])
        self.assertEqual(batches[0][0]["toolStatus"], "awaitingApproval")
        self.assertEqual(batches[3][0]["askQuestion"]["status"], "answered")
        self.assertEqual(batches[5][0]["stepIndex"], 12)

    def test_live_question_request(self):
        b = self.bridge
        with patch.object(b, "LS_CLIENT") as ls, patch.object(b, "STUDIO") as studio:
            ls.call_json.side_effect = [{"steps": [ask()]}, {}]
            answers = [{"writeInResponse": " custom "}, {"selectedOptionIds": ["b", "a"]}]
            payload, status = b._submit_question("test", {"stepIndex": 11, "answers": answers})
            self.assertTrue(payload["ok"])
            self.assertEqual(status, 200)
            args, kwargs = ls.call_json.call_args
            self.assertFalse(kwargs["retry_on_error"])
            self.assertEqual(args[1], "HandleCascadeUserInteraction")
            self.assertEqual(args[2]["cascadeId"], "test")
            interaction = args[2]["interaction"]
            self.assertEqual(interaction["trajectoryId"], "trajectory")
            self.assertEqual(interaction["stepIndex"], 11)
            responses = interaction["askQuestion"]["responses"]
            self.assertEqual(responses[0]["writeInResponse"], "custom")
            self.assertEqual(responses[1]["selectedOptionIds"], ["b", "a"])
            studio.invalidate_activity.assert_called_once_with("test")
            ls.call_json.side_effect = [{"steps": [ask()]}, {}]
            b._submit_question("test", {"stepIndex": 11, "cancelled": True})
            self.assertEqual(ls.call_json.call_args.args[2]["interaction"]["askQuestion"], {"cancelled": True})

    def test_reject_stale_or_invalid_question(self):
        b = self.bridge
        with patch.object(b, "LS_CLIENT") as ls:
            ls.call_json.return_value = {"steps": [ask()]}
            for answer in [{"selectedOptionIds": ["unknown"]}, {"selectedOptionIds": ["one"], "writeInResponse": "x"},
                           {}, {"skipped": True, "selectedOptionIds": ["one"]}]:
                self.assertEqual(b._submit_question("test", {
                    "stepIndex": 11, "answers": [answer, {"skipped": True}],
                })[1], 400)
            self.assertEqual(b._submit_question("test", {"stepIndex": 11, "trajectoryId": "old"})[1], 409)
            ls.call_json.return_value = {"steps": [ask("DONE")]}
            self.assertEqual(b._submit_question("test", {"stepIndex": 11, "cancelled": True})[1], 409)
            self.assertTrue(all(c.args[1] == "GetCascadeTrajectorySteps" for c in ls.call_json.call_args_list))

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
