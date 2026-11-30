"""Route Piper CLI subprocess calls to the native Android Piper engine.

The original scripts keep their existing subprocess.run interface. On Android,
commands such as python -m piper and piper --model are intercepted and
synthesized by piper-kotlin; all other commands pass through unchanged.
"""
import os
import subprocess

_original_run = subprocess.run
_bridge = None


def install(bridge):
    global _bridge
    _bridge = bridge
    if getattr(subprocess.run, "_nice_piper_wrapped", False):
        return

    def android_piper_run(args, *pargs, **kwargs):
        if _bridge is None or isinstance(args, (str, bytes)):
            return _original_run(args, *pargs, **kwargs)
        command = list(args)
        if not command:
            return _original_run(args, *pargs, **kwargs)

        executable = os.path.basename(str(command[0])).lower()
        is_python_module = (
            executable in ("python", "python3") and
            len(command) >= 3 and command[1:3] == ["-m", "piper"]
        )
        if executable != "piper" and not is_python_module:
            return _original_run(args, *pargs, **kwargs)
        if kwargs.get("shell"):
            return _original_run(args, *pargs, **kwargs)

        def option(*names, default=None):
            for index, value in enumerate(command[:-1]):
                if value in names:
                    return str(command[index + 1])
            return default

        model = option("-m", "--model")
        config = option("-c", "--config")
        output = option("-f", "--output_file")
        if not model or not output:
            return _original_run(args, *pargs, **kwargs)
        if not config:
            config = model + ".json"
            if not os.path.isfile(config):
                root, _ = os.path.splitext(model)
                config = root + ".json"

        raw_text = kwargs.get("input")
        if raw_text is None:
            return _original_run(args, *pargs, **kwargs)
        if isinstance(raw_text, bytes):
            raw_text = raw_text.decode("utf-8")
        length_scale = float(option("--length_scale", "--length-scale", default="1.0"))
        noise_scale = float(option("--noise_scale", "--noise-scale", default="0.667"))
        noise_w = float(option("--noise_w", "--noise-w", default="0.8"))

        ok = bool(_bridge.synthesizeToFile(
            str(raw_text), model, config, output,
            length_scale, noise_scale, noise_w
        ))
        if ok:
            result = subprocess.CompletedProcess(args, 0, "", "")
        else:
            error = str(_bridge.getLastError())
            result = subprocess.CompletedProcess(args, 1, "", error)
        if kwargs.get("check") and result.returncode:
            raise subprocess.CalledProcessError(result.returncode, args,
                                                output=result.stdout, stderr=result.stderr)
        return result

    android_piper_run._nice_piper_wrapped = True
    subprocess.run = android_piper_run


def is_installed():
    return _bridge is not None
