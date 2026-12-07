#!/usr/bin/env python3
"""
Idempotent smali patcher for Netflix 9.94.0 TV Player replacement (`TvPlayerOverlay`).
Run inside a decompiled base.apk directory:
    python patch_player_ui.py
"""
import glob
import os
import re
import sys


def find_class_file(root: str, descriptor: str) -> str:
    prefix = root.rstrip("/\\")
    rel = descriptor.strip()[1:-1].split("$")[0]
    parent_rel = os.path.dirname(rel)
    base_name = os.path.basename(rel)
    candidates = []
    for smali_dir in sorted(glob.glob(os.path.join(prefix, "smali*"))):
        candidates.extend(glob.glob(os.path.join(smali_dir, parent_rel, base_name + "*.smali")))
    for path in candidates:
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            for _ in range(5):
                line = fh.readline()
                if not line:
                    break
                if line.startswith(".class ") and line.strip().endswith(descriptor):
                    return path
    for path in glob.iglob(os.path.join(prefix, "smali*", "**", "*.smali"), recursive=True):
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            for _ in range(5):
                line = fh.readline()
                if not line:
                    break
                if line.startswith(".class ") and line.strip().endswith(descriptor):
                    return path
    raise FileNotFoundError(f"Could not find smali class {descriptor} under {prefix}")


def patch_player_activity(root: str) -> str:
    path = find_class_file(root, "Lcom/netflix/mediaclient/ui/player/PlayerActivity;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    changed = False

    # 1. dispatchKeyEvent hook
    if "TvPlayerOverlay;->onDispatchKeyEvent" not in src:
        pattern = re.compile(
            r"(\.method public final dispatchKeyEvent\(Landroid/view/KeyEvent;\)Z\s+\.locals )(\d+)"
        )
        m = pattern.search(src)
        if not m:
            raise RuntimeError("PlayerActivity.dispatchKeyEvent not found")
        locals_n = max(int(m.group(2)), 3)
        inject = (
            f"{m.group(1)}{locals_n}\n\n"
            "    invoke-static {p0, p1}, Lcom/netflix/tvpatch/TvPlayerOverlay;->onDispatchKeyEvent(Lcom/netflix/mediaclient/ui/player/PlayerActivity;Landroid/view/KeyEvent;)Z\n\n"
            "    move-result v0\n\n"
            "    if-eqz v0, :cond_tv_key\n\n"
            "    const/4 v0, 0x1\n\n"
            "    return v0\n\n"
            "    :cond_tv_key"
        )
        src = src[: m.start()] + inject + src[m.end() :]
        changed = True

    # 2. onCreate attach hook (before return-void after clearFlags/addFlags)
    if "TvPlayerOverlay;->attach(" not in src:
        oc_start = src.find(".method public onCreate(Landroid/os/Bundle;)V")
        oc_end = src.find(".end method", oc_start)
        if oc_start < 0 or oc_end < 0:
            raise RuntimeError("PlayerActivity.onCreate not found")
        oc_body = src[oc_start:oc_end]
        for flag_call in (
            "invoke-virtual {v0, v2}, Landroid/view/Window;->clearFlags(I)V",
            "invoke-virtual {v0, v2}, Landroid/view/Window;->addFlags(I)V",
        ):
            target = flag_call + "\n\n    return-void"
            if target in oc_body:
                oc_body = oc_body.replace(
                    target,
                    flag_call
                    + "\n\n    invoke-static/range {p0 .. p0}, Lcom/netflix/tvpatch/TvPlayerOverlay;->attach(Lcom/netflix/mediaclient/ui/player/PlayerActivity;)V\n\n    return-void",
                    1,
                )
        if "TvPlayerOverlay;->attach(" not in oc_body:
            raise RuntimeError("Could not locate attach insertion points in PlayerActivity.onCreate")
        src = src[:oc_start] + oc_body + src[oc_end:]
        changed = True

    # 3. onDestroy detach hook
    if "TvPlayerOverlay;->detach(" not in src:
        pattern = re.compile(r"(\.method public final onDestroy\(\)V\s+\.locals \d+)")
        m = pattern.search(src)
        if not m:
            raise RuntimeError("PlayerActivity.onDestroy not found")
        inject = (
            f"{m.group(1)}\n\n"
            "    invoke-static {p0}, Lcom/netflix/tvpatch/TvPlayerOverlay;->detach(Lcom/netflix/mediaclient/ui/player/PlayerActivity;)V"
        )
        src = src[: m.start()] + inject + src[m.end() :]
        changed = True

    if changed:
        with open(path, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(src)
        return "PATCHED"
    return "ALREADY_PATCHED"


def patch_opv(root: str) -> str:
    path = find_class_file(root, "Lo/opV;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    m = re.search(r"\.method public final b\(Landroid/view/ViewGroup;\)V[\s\S]*?\.end method", src)
    if not m:
        raise RuntimeError("opV.b(ViewGroup) not found")
    target_method = (
        ".method public final b(Landroid/view/ViewGroup;)V\n"
        "    .locals 1\n\n"
        "    const/16 v0, 0x8\n\n"
        "    invoke-virtual {p1, v0}, Landroid/view/View;->setVisibility(I)V\n\n"
        "    return-void\n"
        ".end method"
    )
    if m.group(0) == target_method:
        return "ALREADY_PATCHED"
    src = src[: m.start()] + target_method + src[m.end() :]
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(src)
    return "PATCHED"


def patch_oma(root: str) -> str:
    path = find_class_file(root, "Lo/oma;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    if ":cond_tv_c3" in src:
        return "ALREADY_PATCHED"
    anchor = (
        "invoke-virtual {v1, v0}, Lio/reactivex/disposables/CompositeDisposable;->a(Lio/reactivex/disposables/Disposable;)Z\n\n"
        "    .line 451\n"
    )
    if anchor not in src:
        raise RuntimeError("oma.a(View, Bundle) .line 451 anchor not found")
    inject = (
        anchor
        + "    move-object/from16 v4, p1\n\n"
        "    const/16 v5, 0x8\n\n"
        "    const v1, 0x7f0b0407\n\n"
        "    invoke-virtual {v4, v1}, Landroid/view/View;->findViewById(I)Landroid/view/View;\n\n"
        "    move-result-object v1\n\n"
        "    if-eqz v1, :cond_tv_c1\n\n"
        "    invoke-virtual {v1, v5}, Landroid/view/View;->setVisibility(I)V\n\n"
        "    :cond_tv_c1\n"
        "    const v1, 0x7f0b05e5\n\n"
        "    invoke-virtual {v4, v1}, Landroid/view/View;->findViewById(I)Landroid/view/View;\n\n"
        "    move-result-object v1\n\n"
        "    if-eqz v1, :cond_tv_c2\n\n"
        "    invoke-virtual {v1, v5}, Landroid/view/View;->setVisibility(I)V\n\n"
        "    :cond_tv_c2\n"
        "    const v1, 0x7f0b05e7\n\n"
        "    invoke-virtual {v4, v1}, Landroid/view/View;->findViewById(I)Landroid/view/View;\n\n"
        "    move-result-object v1\n\n"
        "    if-eqz v1, :cond_tv_c3\n\n"
        "    invoke-virtual {v1, v5}, Landroid/view/View;->setVisibility(I)V\n\n"
        "    :cond_tv_c3\n"
        "    return-void\n\n"
    )
    src = src.replace(anchor, inject, 1)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(src)
    return "PATCHED"


def patch_oma_state(root: str) -> str:
    path = find_class_file(root, "Lo/oma$6;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    if "TvPlayerOverlay;->onPlaybackStateChanged" in src:
        return "ALREADY_PATCHED"
    pattern = re.compile(
        r"(\.method public final c\(Lo/jZm;\)V\s+\.locals \d+[\s\S]*?)(    \.line 3)"
    )
    m = pattern.search(src)
    if not m:
        raise RuntimeError("oma$6.c(Lo/jZm;) not found")
    inject = (
        m.group(1)
        + "    move-object/from16 v0, p0\n\n"
        "    iget-object v1, v0, Lo/oma$6;->d:Lo/oma;\n\n"
        "    move-object/from16 v2, p1\n\n"
        "    invoke-static {v1, v2}, Lcom/netflix/tvpatch/TvPlayerOverlay;->onPlaybackStateChanged(Lo/oma;Lo/jZm;)V\n\n"
        + m.group(2)
    )
    src = src[: m.start()] + inject + src[m.end() :]
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(src)
    return "PATCHED"


def patch_lsg(root: str) -> str:
    path = find_class_file(root, "Lo/lSG;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    anchor = "    const v1, 0x7f15052f\n\n    const/4 v2, 0x2\n\n"
    if anchor + "    goto :cond_1\n" in src:
        return "ALREADY_PATCHED"
    if anchor not in src:
        raise RuntimeError("lSG.b() season selector anchor not found")
    src = src.replace(anchor, anchor + "    goto :cond_1\n\n", 1)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(src)
    return "PATCHED"


def patch_lue(root: str) -> str:
    path = find_class_file(root, "Lo/lUe;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    if "TvPlayerOverlay;->attachEpisodesDialog" in src:
        return "ALREADY_PATCHED"
    anchor = "    iput-object v1, v0, Lo/lUe;->aF:Lo/lUj;\n\n    return-void"
    if anchor not in src:
        raise RuntimeError("lUe.a(View, Bundle) anchor not found")
    replace = (
        "    iput-object v1, v0, Lo/lUe;->aF:Lo/lUj;\n\n"
        "    iget-object v1, v0, Lo/buK;->h:Landroid/app/Dialog;\n\n"
        "    if-eqz v1, :cond_skip_tvpatch\n\n"
        "    invoke-virtual {v1}, Landroid/app/Dialog;->getWindow()Landroid/view/Window;\n\n"
        "    move-result-object v2\n\n"
        "    if-eqz v2, :cond_skip_tvpatch\n\n"
        "    invoke-virtual {v2}, Landroid/view/Window;->getDecorView()Landroid/view/View;\n\n"
        "    move-result-object v2\n\n"
        "    invoke-static {v1, v2}, Lcom/netflix/tvpatch/TvPlayerOverlay;->attachEpisodesDialog(Landroid/app/Dialog;Landroid/view/View;)V\n\n"
        "    :cond_skip_tvpatch\n"
        "    return-void"
    )
    src = src.replace(anchor, replace, 1)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(src)
    return "PATCHED"


def patch_oma_completion(root: str) -> str:
    path = find_class_file(root, "Lo/oma;")
    with open(path, "r", encoding="utf-8") as fh:
        src = fh.read()
    if "TvPlayerOverlay;->shouldSuppressCompletionExit" in src:
        return "ALREADY_PATCHED"
    bc_match = re.search(
        r"(\.method public final bc\(\)V\b.*?\.end method)",
        src,
        re.DOTALL,
    )
    if not bc_match:
        raise RuntimeError("oma.bc()V not found")
    bc_body = bc_match.group(1)
    pattern = re.compile(
        r"(invoke-interface \{v0\}, Lo/onA;->f\(\)Z\s+"
        r"move-result v0\s+"
        r"if-nez v0, :(cond_\w+)\s+)"
        r"((?:\.line \d+\s+)?"
        r"invoke-direct \{p0\}, Lo/oma;->br\(\)V\s+"
        r"(?:\.line \d+\s+)?"
        r"invoke-virtual \{p0\}, Lo/oma;->aE\(\)V)"
    )
    m = pattern.search(bc_body)
    if not m:
        raise RuntimeError("oma.bc() completion exit anchor not found")
    cond_label = m.group(2)
    guard = (
        f"{m.group(1)}"
        "invoke-static {p0}, Lcom/netflix/tvpatch/TvPlayerOverlay;->shouldSuppressCompletionExit(Lo/oma;)Z\n\n"
        "    move-result v0\n\n"
        f"    if-nez v0, :{cond_label}\n\n"
        f"    {m.group(3)}"
    )
    new_bc_body = bc_body[:m.start()] + guard + bc_body[m.end():]
    src = src[:bc_match.start()] + new_bc_body + src[bc_match.end():]
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(src)
    return "PATCHED"


def main() -> None:
    root = sys.argv[1] if len(sys.argv) > 1 else os.getcwd()
    results = {
        "PlayerActivity": patch_player_activity(root),
        "opV": patch_opv(root),
        "oma": patch_oma(root),
        "oma.bc": patch_oma_completion(root),
        "oma$6": patch_oma_state(root),
        "lSG": patch_lsg(root),
        "lUe": patch_lue(root),
    }
    for name, status in results.items():
        print(f"[patch_player_ui] {name}: {status}")


if __name__ == "__main__":
    main()
