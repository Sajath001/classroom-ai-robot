"""
Mode 1: Autonomous Syllabus Planner, Interactive Teaching & Student Q&A.

Upgrades:
  - Multi-turn `ConversationMemory` so student follow-up questions keep full context
  - Supports `.txt`, `.md`, and optional `.pdf` (if `pypdf` is installed)
  - Voice controls during teaching: "repeat", "skip", "stop tutor"
"""

from __future__ import annotations

import json
import textwrap
from datetime import date
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import config
from core.gemini_client import ConversationMemory
from modes import BaseMode, RobotContext

SCHEDULE_PATH = config.SYLLABUS_DIR / "daily_schedule.json"
PROGRESS_PATH = config.SYLLABUS_DIR / "tutor_progress.json"


def _pdf_escape(text: str) -> str:
    """Escape ASCII text safely for a PDF 1.4 literal string."""
    safe = text.encode("latin-1", errors="replace").decode("latin-1")
    return safe.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")


def write_simple_pdf(pdf_path: Path, title: str, lines: List[str]) -> Path:
    """Generate a clean, zero-dependency multi-page PDF 1.4 document."""
    wrapped: List[str] = []
    for raw in lines:
        if not raw.strip():
            wrapped.append("")
        else:
            wrapped.extend(textwrap.wrap(raw, width=88) or [""])

    lines_per_page = 46
    pages_lines: List[List[str]] = [
        wrapped[i : i + lines_per_page] for i in range(0, max(1, len(wrapped)), lines_per_page)
    ]

    objects: List[bytes] = []
    # 1: Catalog, 2: Pages, 3: Helvetica Font, 4: Helvetica-Bold Font
    page_obj_ids: List[int] = []
    next_id = 5
    page_contents: List[Tuple[int, int, bytes]] = []
    for page_idx, plines in enumerate(pages_lines):
        content_id = next_id
        page_id = next_id + 1
        next_id += 2
        page_obj_ids.append(page_id)

        stream_cmds = ["BT", "/F2 14 Tf", "50 792 Td", f"({_pdf_escape(title)}) Tj"]
        if page_idx > 0:
            stream_cmds.append(f"/F1 9 Tf 0 -16 Td (Page {page_idx + 1}) Tj")
        stream_cmds.extend(["/F1 10 Tf", "0 -22 Td", "15 TL"])
        for line in plines:
            stream_cmds.append(f"({_pdf_escape(line)}) Tj T*")
        stream_cmds.append("ET")
        stream_bytes = "\n".join(stream_cmds).encode("latin-1", errors="replace")
        page_contents.append((content_id, page_id, stream_bytes))

    kids = " ".join(f"{pid} 0 R" for pid in page_obj_ids)
    objects.append(b"1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
    objects.append(f"2 0 obj\n<< /Type /Pages /Kids [{kids}] /Count {len(page_obj_ids)} >>\nendobj\n".encode("ascii"))
    objects.append(b"3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n")
    objects.append(b"4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n")

    for content_id, page_id, stream_bytes in page_contents:
        objects.append(
            f"{content_id} 0 obj\n<< /Length {len(stream_bytes)} >>\nstream\n".encode("ascii")
            + stream_bytes
            + b"\nendstream\nendobj\n"
        )
        objects.append(
            f"{page_id} 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
            f"/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents {content_id} 0 R >>\nendobj\n".encode("ascii")
        )

    out = bytearray(b"%PDF-1.4\n")
    offsets: List[int] = [0]
    for obj in objects:
        offsets.append(len(out))
        out.extend(obj)

    xref_pos = len(out)
    out.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode("ascii"))
    for off in offsets[1:]:
        out.extend(f"{off:010d} 00000 n \n".encode("ascii"))
    out.extend(
        f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref_pos}\n%%EOF\n".encode("ascii")
    )
    pdf_path.parent.mkdir(parents=True, exist_ok=True)
    pdf_path.write_bytes(bytes(out))
    return pdf_path


def export_lesson_plan_files(
    schedule: Dict[str, Any],
    subjects_dir: Optional[Path] = None,
) -> Tuple[Path, Path]:
    """Save the generated day-by-day teaching plan inside `subjects/` as both `.txt` and `.pdf`."""
    out_dir = subjects_dir if subjects_dir is not None else config.SUBJECTS_DIR
    out_dir.mkdir(parents=True, exist_ok=True)

    course_title = str(schedule.get("course_title", "Teaching_Plan")).strip() or "Teaching_Plan"
    safe_name = "".join(c if c.isalnum() or c in "-_ " else "_" for c in course_title).strip().replace(" ", "_")
    safe_name = safe_name or "Teaching_Plan"

    lines: List[str] = [
        f"Subject / Course: {course_title}",
        f"Generated Date: {date.today().isoformat()}",
        "=" * 60,
        "",
    ]
    for idx, day in enumerate(schedule.get("days", []), start=1):
        day_num = day.get("day", idx)
        topic = str(day.get("topic", f"Day {day_num}")).strip()
        lines.append(f"Day {day_num}: {topic}")
        for pt in day.get("key_points", []):
            lines.append(f"  - {pt}")
        quiz = str(day.get("quiz_question", "")).strip()
        if quiz:
            lines.append(f"  Quiz Question: {quiz}")
        lines.append("")

    txt_path = out_dir / f"{safe_name}_lesson_plan.txt"
    pdf_path = out_dir / f"{safe_name}_lesson_plan.pdf"
    txt_path.write_text("\n".join(lines), encoding="utf-8")
    write_simple_pdf(pdf_path, f"Pocket Teaching Plan - {course_title}", lines)
    return txt_path, pdf_path


class TutorMode(BaseMode):
    NAME = "TUTOR"

    def __init__(self, ctx: RobotContext) -> None:
        super().__init__(ctx)
        self._memory = ConversationMemory(max_turns=10)

    # -------------------------------------------------------------------------
    # Syllabus Ingestion & Planning
    # -------------------------------------------------------------------------
    def _load_raw_syllabus(self) -> Optional[str]:
        """Prefer newest local syllabus file in subjects/ (excluding exported lesson plans)."""
        candidates = sorted(
            [
                p
                for p in config.SYLLABUS_DIR.iterdir()
                if p.is_file()
                and p.suffix.lower() in {".txt", ".md", ".pdf"}
                and p.name not in {"daily_schedule.json", "tutor_progress.json"}
                and not p.stem.endswith("_lesson_plan")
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
        """Persist syllabus uploaded from mobile app inside subjects/ as TXT + PDF."""
        safe_name = "".join(
            c if c.isalnum() or c in "-_" else "_" for c in (title or "cloud_syllabus")
        )
        config.SYLLABUS_DIR.mkdir(parents=True, exist_ok=True)
        out_path = config.SYLLABUS_DIR / f"{safe_name}.txt"
        out_path.write_text(content, encoding="utf-8")
        write_simple_pdf(
            config.SYLLABUS_DIR / f"{safe_name}.pdf",
            f"Subject Syllabus - {title or safe_name}",
            content.splitlines(),
        )
        if SCHEDULE_PATH.exists():
            SCHEDULE_PATH.unlink()
        self.logger.info("Saved cloud syllabus (TXT + PDF) to %s", out_path)
        return out_path

    def _sync_plan_to_cloud(self, schedule: Dict[str, Any], progress: Optional[Dict[str, Any]] = None) -> None:
        if not hasattr(self.ctx.cloud, "upload_lesson_plan"):
            return
        prog = progress if progress is not None else self._load_progress()
        done_nums = [
            int(item.get("day", 0))
            for item in prog.get("completed_days", [])
            if isinstance(item, dict) and item.get("day") is not None
        ]
        self.ctx.cloud.upload_lesson_plan(
            schedule=schedule,
            current_day_index=int(prog.get("current_day_index", 0)),
            completed_days=done_nums,
        )

    def _get_or_generate_schedule(self) -> Dict[str, Any]:
        if SCHEDULE_PATH.exists():
            try:
                schedule = json.loads(SCHEDULE_PATH.read_text(encoding="utf-8"))
                self._sync_plan_to_cloud(schedule)
                return schedule
            except Exception as exc:
                self.logger.warning("Corrupt schedule JSON (%s); regenerating.", exc)

        # Reuse plan already generated by the Android app in Firebase if available
        if self.ctx.cloud.enabled:
            remote_plan = self.ctx.cloud.get_node("robot/lesson_plan")
            if isinstance(remote_plan, dict) and remote_plan.get("days"):
                SCHEDULE_PATH.write_text(json.dumps(remote_plan, indent=2), encoding="utf-8")
                export_lesson_plan_files(remote_plan, subjects_dir=config.SYLLABUS_DIR)
                self.logger.info("Loaded day-by-day lesson plan from Firebase -> %s", SCHEDULE_PATH)
                return remote_plan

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
        txt_plan, pdf_plan = export_lesson_plan_files(schedule, subjects_dir=config.SYLLABUS_DIR)
        self._sync_plan_to_cloud(schedule)
        self.logger.info("Generated daily schedule -> %s (TXT=%s, PDF=%s)", SCHEDULE_PATH, txt_plan.name, pdf_plan.name)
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
        self._sync_plan_to_cloud(schedule, progress)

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
