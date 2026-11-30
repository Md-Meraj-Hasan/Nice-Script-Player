"""Android entry point for the original console-based script workflows.

The original scripts remain usable on desktop. Android supplies a writable
workspace and the values collected by its UI; this module adapts input() and
captures progress without rewriting each script's processing pipeline.
"""
import contextlib
import importlib.util
import io
import json
import os
import sys
import traceback
from pathlib import Path


SCRIPT_FILES = {
    "book_reader": "book_read1.py",
    "offline_script_mp3": "offline_script_mp3.py",
    "cartoon_talking": "cartoon_talking.py",
    "auto_detect_script_mp3": "auto_detect_script_mp3.py",
    "hindi_script_mp3": "hindi_script_mp3.py",
    "pro_urdu_mp3": "pro_urdu_script_mp3.py",
    "male_female_mp3": "male_female_mp3.py",
}


def run_script(script_id, input_values_json, workspace):
    """Run one original script with UI-provided input() answers.

    Returns JSON containing success, captured console output and output paths.
    """
    script_name = SCRIPT_FILES.get(str(script_id))
    if not script_name:
        return json.dumps({"success": False, "error": "Unknown script: " + str(script_id)})

    script_dir = Path(__file__).resolve().parent
    work_dir = Path(workspace).resolve()
    work_dir.mkdir(parents=True, exist_ok=True)
    for folder in ("temp", "outputs", "assets", "assets/bgm", "assets/scenes"):
        (work_dir / folder).mkdir(parents=True, exist_ok=True)

    try:
        values = json.loads(input_values_json or "[]")
        if not isinstance(values, list):
            raise ValueError("input_values_json must be a JSON array")
    except Exception as exc:
        return json.dumps({"success": False, "error": "Invalid input values: " + str(exc)})

    answers = iter(str(value) for value in values)
    prompts = []

    def ui_input(prompt=""):
        prompts.append(str(prompt))
        try:
            return next(answers)
        except StopIteration:
            raise RuntimeError(
                "More input is required. Missing answer for: " + str(prompt)
            )

    output = io.StringIO()
    old_input = __builtins__["input"] if isinstance(__builtins__, dict) else __builtins__.input
    old_cwd = Path.cwd()
    old_workspace = os.environ.get("NICE_SCRIPT_WORKDIR")
    sys.path.insert(0, str(script_dir))
    try:
        os.environ["NICE_SCRIPT_WORKDIR"] = str(work_dir)
        os.chdir(work_dir)
        if isinstance(__builtins__, dict):
            __builtins__["input"] = ui_input
        else:
            __builtins__.input = ui_input

        module_name = "_nice_android_" + str(script_id)
        spec = importlib.util.spec_from_file_location(module_name, script_dir / script_name)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            module.main()
        remaining = list(answers)
        produced = [
            str(path.relative_to(work_dir))
            for path in (work_dir / "outputs").glob("*")
            if path.is_file()
        ]
        return json.dumps({
            "success": True,
            "stdout": output.getvalue(),
            "prompts": prompts,
            "unused_inputs": remaining,
            "outputs": produced,
        }, ensure_ascii=False)
    except Exception as exc:
        return json.dumps({
            "success": False,
            "stdout": output.getvalue(),
            "prompts": prompts,
            "error": str(exc),
            "traceback": traceback.format_exc(),
        }, ensure_ascii=False)
    finally:
        if isinstance(__builtins__, dict):
            __builtins__["input"] = old_input
        else:
            __builtins__.input = old_input
        os.chdir(old_cwd)
        if old_workspace is None:
            os.environ.pop("NICE_SCRIPT_WORKDIR", None)
        else:
            os.environ["NICE_SCRIPT_WORKDIR"] = old_workspace
        try:
            sys.path.remove(str(script_dir))
        except ValueError:
            pass
