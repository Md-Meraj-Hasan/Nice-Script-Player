"""Android entry point for the original console-based script workflows.

The original scripts remain usable on desktop. Android supplies a writable
workspace and the values collected by its UI; this module adapts input() and
captures progress without rewriting each script's processing pipeline.
"""
import builtins
import contextlib
import ast
import importlib.util
import io
import json
import os
import sys
import traceback
from pathlib import Path


SCRIPT_FILES = {
    "book_reader": "book_read1.py",
    "cartoon_talking": "cartoon_talking.py",
    "auto_detect_script_mp3": "auto_detect_script_mp3.py",
    "hindi_script_mp3": "hindi_script_mp3.py",
    "pro_urdu_mp3": "pro_urdu_script_mp3.py",
    "male_female_mp3": "male_female_mp3.py",
}


def get_script_info(script_id):
    """Return ordered input() prompts extracted from the original script."""
    script_name = SCRIPT_FILES.get(str(script_id))
    if not script_name:
        return json.dumps({"success": False, "error": "Unknown script: " + str(script_id)})
    source = Path(__file__).resolve().parent / script_name
    try:
        source_text = source.read_text(encoding="utf-8")
        tree = ast.parse(source_text)
        prompts = []
        for node in ast.walk(tree):
            if not isinstance(node, ast.Call):
                continue
            if not isinstance(node.func, ast.Name) or node.func.id != "input":
                continue
            if not node.args:
                prompt = ""
            elif isinstance(node.args[0], ast.Constant):
                prompt = str(node.args[0].value)
            else:
                prompt = ast.get_source_segment(source_text, node.args[0]) or "Enter value"
            prompts.append({"line": node.lineno, "prompt": prompt})
        prompts.sort(key=lambda item: item["line"])
        return json.dumps({"success": True, "id": str(script_id), "title": script_name, "inputs": prompts}, ensure_ascii=False)
    except Exception as exc:
        return json.dumps({"success": False, "error": str(exc)})


def resolve_script_file_input(prompt, value, workspace):
    """Resolve a manually typed script filename anywhere under the copied Assets workspace."""
    prompt_text = str(prompt).lower()
    if not any(word in prompt_text for word in ("script", "file", "subtitle")):
        return value

    raw = str(value).strip()
    if not raw:
        return value

    root = Path(workspace).resolve()
    supplied = Path(raw)
    names = [supplied.name]
    if not supplied.suffix:
        names = [supplied.name + ".txt", supplied.name + ".pdf"]

    # Respect an explicitly entered relative path first (for example stories/story.txt).
    direct_candidates = []
    for name in names:
        candidate = supplied if supplied.suffix else supplied.with_name(name)
        if not candidate.is_absolute():
            candidate = root / candidate
        direct_candidates.append(candidate.resolve())

    for candidate in direct_candidates:
        if candidate.is_file():
            try:
                return candidate.relative_to(root).as_posix()
            except ValueError:
                return str(candidate)

    # Basename lookup is recursive so files in Assets subfolders are found too.
    excluded = {"temp", "outputs", "__pycache__"}
    matches = []
    wanted = {name.casefold() for name in names}
    for candidate in root.rglob("*"):
        if not candidate.is_file() or candidate.name.casefold() not in wanted:
            continue
        try:
            relative = candidate.relative_to(root)
        except ValueError:
            continue
        if any(part.casefold() in excluded for part in relative.parts):
            continue
        matches.append(candidate)

    # De-duplicate paths and sort for stable, readable ambiguity messages.
    matches = sorted(set(matches), key=lambda item: item.as_posix().casefold())
    if len(matches) == 1:
        return matches[0].relative_to(root).as_posix()
    if len(matches) > 1:
        choices = "\\n".join(
            "  - " + item.relative_to(root).as_posix() for item in matches
        )
        raise ValueError(
            "Same filename multiple folders mein mila. Exact relative path enter karein:\\n"
            + choices
        )
    return value


def run_script(script_id, input_values_json, workspace, input_bridge=None):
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
        if input_bridge is not None:
            answer = str(input_bridge.readInput(str(prompt), output.getvalue()))
        else:
            try:
                answer = next(answers)
            except StopIteration:
                raise RuntimeError(
                    "More input is required. Missing answer for: " + str(prompt)
                )
        return resolve_script_file_input(prompt, answer, work_dir)

    class LiveConsole(io.StringIO):
        def write(self, value):
            count = super().write(value)
            if input_bridge is not None and value:
                try:
                    input_bridge.onConsoleOutput(str(value))
                except Exception:
                    pass
            return count

    output = LiveConsole()
    old_input = builtins.input
    old_cwd = Path.cwd()
    old_workspace = os.environ.get("NICE_SCRIPT_WORKDIR")
    old_assets_bridge = getattr(builtins, "NICE_ASSETS_BRIDGE", None)
    had_assets_bridge = hasattr(builtins, "NICE_ASSETS_BRIDGE")
    sys.path.insert(0, str(script_dir))
    try:
        os.environ["NICE_SCRIPT_WORKDIR"] = str(work_dir)
        os.chdir(work_dir)
        builtins.input = ui_input
        if input_bridge is not None:
            builtins.NICE_ASSETS_BRIDGE = input_bridge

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
        completed = bool(produced)
        return json.dumps({
            "success": completed,
            "stdout": output.getvalue(),
            "prompts": prompts,
            "unused_inputs": remaining,
            "outputs": produced,
            "error": "" if completed else "Script finished without creating an output file. Check the processing log above.",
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
        builtins.input = old_input
        if had_assets_bridge:
            builtins.NICE_ASSETS_BRIDGE = old_assets_bridge
        else:
            try:
                del builtins.NICE_ASSETS_BRIDGE
            except AttributeError:
                pass
        os.chdir(old_cwd)
        if old_workspace is None:
            os.environ.pop("NICE_SCRIPT_WORKDIR", None)
        else:
            os.environ["NICE_SCRIPT_WORKDIR"] = old_workspace
        try:
            sys.path.remove(str(script_dir))
        except ValueError:
            pass
