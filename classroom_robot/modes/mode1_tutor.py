"""
Mode 1: Autonomous Syllabus Planner, Interactive Teaching & Student Q&A.

Upgrades:
  - Multi-turn `ConversationMemory` so student follow-up questions keep full context
  - Supports `.txt`, `.md`, and optional `.pdf` (if `pypdf` is installed)
  - Voice controls during teaching: "repeat", "skip", "stop tutor"
"""

from __future__ import annotations

import json
from datetime import date
from pathlib import Path
from typing import Any, Dict, Optional

import config
from core.gemini_client import ConversationMemory
from modes import BaseMode, RobotContext

SCHEDULE_PATH = config.SYLLABUS_DIR / "daily_schedule.json"
PROGRESS_PATH = config.SYLLABUS_DIR / "tutor_progress.json"


class TutorMode(BaseMode):
    NAME = "TUTOR"

    def __init__(self, ctx: RobotContext) -> None:
        super().__init__(ctx)
        self._memory = ConversationMemory(max_turns=10)

    # -------------------------------------------------------------------------
    # Syllabus Ingestion & Planning
    # -------------------------------------------------------------------------
    def _load_raw_syllabus(self) -> Optional[str]:
        """Prefer newest local syllabus file in data/syllabus/."""
        candidates = sorted(
            [
                p
                for p in config.SYLLABUS_DIR.iterdir()
                if p.is_file()
                and p.suffix.lower() in {".txt", ".md", ".pdf"}
                and p.name not in {"daily_schedule.json", "tutor_progress.json"}
            ],
            key=lambda p: p.stat().st_mtime,
            reverse=True,
        )
        if not candidates:
            return None
        chosen = candidates[0]
        self.logger.info("Loaded syllabus file: %s", chosen.name)

        if chosen.suffix.lower() == ".pdf":
            try:
                from pypdf import PdfReader

                reader = PdfReader(str(chosen))
                return "\n".join(page.extract_text() or "" for page in reader.pages)
            except ImportError:
                self.logger.warning("PDF syllabus found but `pypdf` is not installed.")
                return None

        return chosen.read_text(encoding="utf-8")

    def save_cloud_syllabus(self, title: str, content: str) -> Path:
        """Persist syllabus uploaded from mobile app and invalidate cached schedule."""
        safe_name = "".join(
            c if c.isalnum() or c in "-_" else "_" for c in (title or "cloud_syllabus")
        )
        out_path = config.SYLLABUS_DIR / f"{safe_name}.txt"
        out_path.write_text(content, encoding="utf-8")
        if SCHEDULE_PATH.exists():
            SCHEDULE_PATH.unlink()
        self.logger.info("Saved cloud syllabus to %s", out_path)
        return out_path

    def _get_or_generate_schedule(self) -> Dict[str, Any]:
        if SCHEDULE_PATH.exists():
            try:
                return json.loads(SCHEDULE_PATH.read_text(encoding="utf-8"))
            except Exception as exc:
                self.logger.warning("Corrupt schedule JSON (%s); regenerating.", exc)

        raw_syllabus = self._load_raw_syllabus()
        if not raw_syllabus and self.ctx.cloud.enabled:
            remote_syl = self.ctx.cloud.get_node("robot/syllabus")
            if isinstance(remote_syl, dict) and str(remote_syl.get("content", "")).strip():
                self.save_cloud_syllabus(
                    title=str(remote_syl.get("title", "cloud_syllabus")),
                    content=str(remote_syl["content"]),
                )
                raw_syllabus = self._load_raw_syllabus()
        if not raw_syllabus:
            raise FileNotFoundError(
                f"No syllabus .txt/.md/.pdf found in {config.SYLLABUS_DIR}."
            )

        self.ctx.audio.speak("Analyzing your course syllabus and generating a daily teaching plan.")
        prompt = (
            "Convert the following course syllabus into a structured JSON daily teaching schedule. "
            "Return strictly JSON with schema: "
            '{"course_title": str, "days": [{"day": int, "topic": str, "key_points": [str], "quiz_question": str}]}. '
            "Keep each key_point concise (1-2 spoken sentences suitable for classroom TTS).\n\n"
            f"SYLLABUS:\n{raw_syllabus}"
        )
        schedule = self.ctx.gemini.generate_json(
            prompt=prompt,
            system_instruction="You are an expert engineering professor creating clear spoken classroom lessons.",
        )
        SCHEDULE_PATH.write_text(json.dumps(schedule, indent=2), encoding="utf-8")
        self.logger.info("Generated daily schedule -> %s", SCHEDULE_PATH)
        return schedule

    def _load_progress(self) -> Dict[str, Any]:
        if PROGRESS_PATH.exists():
            try:
                return json.loads(PROGRESS_PATH.read_text(encoding="utf-8"))
            except Exception:
                pass
        return {"current_day_index": 0, "completed_days": []}

    def _save_progress(self, progress: Dict[str, Any]) -> None:
        PROGRESS_PATH.write_text(json.dumps(progress, indent=2), encoding="utf-8")

    # -------------------------------------------------------------------------
    # Main Teaching & Q&A Loop
    # -------------------------------------------------------------------------
    def run(self) -> None:
        self.reset()
        self._memory.clear()
        self.logger.info("Starting Mode 1: Autonomous Tutor & Syllabus Planner.")
        self.ctx.cloud.upload_log("INFO", self.NAME, "Tutor mode started.")

        try:
            schedule = self._get_or_generate_schedule()
        except Exception as exc:
            self.logger.error("Syllabus planning failed: %s", exc)
            self.ctx.audio.speak("I could not find or parse a syllabus file. Please upload one.")
            return

        days = schedule.get("days", [])
        if not days:
            self.ctx.audio.speak("The syllabus schedule has no lessons configured.")
            return

        progress = self._load_progress()
        day_idx = int(progress.get("current_day_index", 0)) % len(days)
        lesson = days[day_idx]

        course_title = schedule.get("course_title", "Robotics Course")
        topic = lesson.get("topic", f"Day {day_idx + 1}")
        key_points = lesson.get("key_points", [])
        quiz_q = lesson.get("quiz_question", "")

        self.ctx.audio.speak(
            f"Welcome to {course_title}. Today is Day {lesson.get('day', day_idx + 1)}: {topic}.",
            blocking=True,
        )
        self.ctx.cloud.upload_log("INFO", self.NAME, f"Teaching Day {day_idx + 1}: {topic}")

        # Deliver lesson points with interactive Q&A pauses and repeat/skip voice commands
        idx = 0
        while idx < len(key_points) and not self.stop_event.is_set():
            point = key_points[idx]
            self.ctx.audio.speak(f"Point {idx + 1}. {point}", blocking=True)

            if self.stop_event.is_set():
                return

            heard = self.ctx.audio.listen(
                prompt_hint=f"Question in Tamil/English on Point {idx + 1}? ('repeat', 'skip', 'stop', or Enter)",
                timeout=4.5,
                gemini_client=self.ctx.gemini,
            )
            if heard:
                low = heard.lower()
                if any(w in low for w in ("stop tutor", "exit mode", "quit", "stop")):
                    self.ctx.audio.speak("Ending today's tutoring session.", blocking=True)
                    return
                if "repeat" in low:
                    continue
                if "skip" in low:
                    idx += 1
                    continue
                self._answer_student_question(course_title, topic, point, heard)

            idx += 1

        # End-of-lesson comprehension check
        if quiz_q and not self.stop_event.is_set():
            self.ctx.audio.speak(f"Quick review question: {quiz_q}", blocking=True)
            answer = self.ctx.audio.listen(
                prompt_hint="Student answer to quiz question",
                timeout=6.0,
            )
            if answer:
                feedback = self.ctx.gemini.generate_text(
                    prompt=(
                        f"Topic: {topic}\nQuiz Question: {quiz_q}\nStudent Answer: {answer}\n"
                        "Give brief, encouraging spoken feedback (2 sentences max) telling the student "
                        "if they are right and clarifying any misconception."
                    ),
                    system_instruction="You are a warm, concise classroom robot tutor.",
                    memory=self._memory,
                )
                self.ctx.audio.speak(feedback, blocking=True)

        # Open Q&A floor
        if not self.stop_event.is_set():
            self.ctx.audio.speak(
                "That concludes today's points. Do you have any final questions?",
                blocking=True,
            )
            final_q = self.ctx.audio.listen(
                prompt_hint="Final student question (Tamil or English)",
                timeout=5.0,
                gemini_client=self.ctx.gemini,
            )
            if final_q and not any(w in final_q.lower() for w in ("no", "none", "exit", "stop")):
                self._answer_student_question(
                    course_title, topic, "; ".join(key_points), final_q
                )

        # Advance schedule progress
        progress["completed_days"].append(
            {
                "day": lesson.get("day", day_idx + 1),
                "topic": topic,
                "date": date.today().isoformat(),
            }
        )
        progress["current_day_index"] = (day_idx + 1) % len(days)
        self._save_progress(progress)

        self.ctx.audio.speak(
            "Great session everyone! Lesson progress has been logged.", blocking=True
        )
        self.ctx.cloud.upload_log("INFO", self.NAME, f"Completed lesson: {topic}")

    def _answer_student_question(
        self, course: str, topic: str, context_point: str, question: str
    ) -> None:
        self.logger.info("Answering bilingual student question: %s", question)
        result = self.ctx.gemini.ask_bilingual_with_research(
            question=question,
            course_context=f"Course: {course}\nCurrent Topic: {topic}\nLesson Point: {context_point}",
            memory=self._memory,
        )
        reply = result["answer"]
        reply_lang = result["reply_language"]
        self.ctx.audio.speak(reply, blocking=True, language=reply_lang)
        self.ctx.cloud.upload_qa_history(
            {
                "mode": self.NAME,
                "topic": topic,
                "question": result.get("transcript", question),
                "detected_lang": result.get("detected_language", "en"),
                "reply_lang": reply_lang,
                "researched": result.get("researched", False),
                "answer": reply,
            }
        )
