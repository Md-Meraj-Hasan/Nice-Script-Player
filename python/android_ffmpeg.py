"""Compatibility adapter for Python scripts which call ffmpeg/ffprobe via subprocess.

Install with install(bridge) before importing/running a source script. Non-FFmpeg
subprocess commands are passed through unchanged.
"""
import json
import os
import subprocess
import sys

_original_run = subprocess.run
_bridge = None


def install(bridge):
    global _bridge
    _bridge = bridge
    if (
        getattr(subprocess.run, "_nice_script_player_wrapped", False)
        or getattr(subprocess.run, "_nice_piper_wrapped", False)
    ):
        return

    def android_aware_run(args, *pargs, **kwargs):
        if _bridge is None or isinstance(args, (str, bytes)):
            return _original_run(args, *pargs, **kwargs)

        command = list(args)
        if not command:
            return _original_run(args, *pargs, **kwargs)

        executable = os.path.basename(str(command[0])).lower()
        if executable not in ("ffmpeg", "ffprobe"):
            return _original_run(args, *pargs, **kwargs)

        if kwargs.get("shell"):
            return _original_run(args, *pargs, **kwargs)

        input_value = kwargs.get("input")
        if input_value not in (None, b"", ""):
            raise ValueError("Android FFmpeg bridge does not support stdin input")

        payload = _bridge.executeJson(
            json.dumps([str(x) for x in command]), executable == "ffprobe"
        )
        result = json.loads(str(payload))
        returncode = int(result.get("returncode", 1))
        if returncode != 0:
            diagnostic = result.get("stderr") or result.get("stdout") or "FFmpeg returned a non-zero exit code"
            print("[ANDROID FFMPEG ERROR] " + str(diagnostic)[-12000:], file=sys.stderr)
        text_mode = bool(kwargs.get("text") or kwargs.get("universal_newlines"))
        stdout = result.get("stdout", "")
        stderr = result.get("stderr", "")
        if not text_mode:
            stdout = stdout.encode("utf-8")
            stderr = stderr.encode("utf-8")
        completed = subprocess.CompletedProcess(
            args, returncode, stdout, stderr
        )
        if kwargs.get("check") and completed.returncode:
            raise subprocess.CalledProcessError(
                completed.returncode, args, output=stdout, stderr=stderr
            )
        return completed

    android_aware_run._nice_script_player_wrapped = True
    subprocess.run = android_aware_run


def is_installed():
    return _bridge is not None
