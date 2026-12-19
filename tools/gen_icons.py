#!/usr/bin/env python3
"""生成 io.xlist.ui.icons.XlistIcons.kt（本地图标集）。

为什么不直接用 androidx.compose.material:material-icons-extended：
  - 它打包 10661 个图标（debug dex +13.7MB / +23.5k 方法），本项目只用 46 个；
    debug 构建不跑 R8，未引用的一个都裁不掉。
  - material-icons-core 也带 250 个类（debug +515KB），我们只用 11 个。
  - 两者都停在 1.7.8（Google 已冻结该 artifact）。

用法（在仓库根目录）：
    python3 tools/gen_icons.py              # 缓存命中则直接生成
    python3 tools/gen_icons.py --refresh    # 强制重新下载 sources jar

新增图标：往 NEEDED 里加一行，重跑脚本。

路径数据复制自 androidx material-icons 源码（Apache License 2.0）。
"""
from __future__ import annotations

import argparse
import io
import os
import re
import sys
import urllib.request
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
DEST = REPO_ROOT / "app/src/main/java/io/xlist/ui/icons/XlistIcons.kt"
CACHE = REPO_ROOT / ".gradle/icon-sources"

# material-icons 已冻结在 1.7.8，不要升级（没有更新版本）
VERSION = "1.7.8"
MAVEN = "https://dl.google.com/dl/android/maven2/androidx/compose/material"
ARTIFACTS = {
    "core": f"{MAVEN}/material-icons-core-android/{VERSION}/material-icons-core-android-{VERSION}-sources.jar",
    "ext": f"{MAVEN}/material-icons-extended-android/{VERSION}/material-icons-extended-android-{VERSION}-sources.jar",
}

# 项目实际用到的 46 个图标（来源: 全仓 grep 'Icons.\w+\.Filled\.\w+' 去重）
NEEDED = """
AutoMirrored.Filled.ArrowBack
AutoMirrored.Filled.InsertDriveFile
AutoMirrored.Filled.VolumeDown
AutoMirrored.Filled.VolumeMute
AutoMirrored.Filled.VolumeOff
AutoMirrored.Filled.VolumeUp
Filled.AccountCircle
Filled.Add
Filled.AudioFile
Filled.Brightness5
Filled.Brightness6
Filled.Brightness7
Filled.Close
Filled.Code
Filled.ContentCopy
Filled.Delete
Filled.Description
Filled.Download
Filled.DownloadDone
Filled.DriveFileMove
Filled.Edit
Filled.ErrorOutline
Filled.FastForward
Filled.FastRewind
Filled.Folder
Filled.Image
Filled.Language
Filled.Lock
Filled.LockOpen
Filled.MusicNote
Filled.Pause
Filled.PictureAsPdf
Filled.PlayArrow
Filled.QueueMusic
Filled.Refresh
Filled.Repeat
Filled.RepeatOne
Filled.Settings
Filled.Shuffle
Filled.SkipNext
Filled.SkipPrevious
Filled.Speed
Filled.Star
Filled.Stop
Filled.Timer
Filled.VideoFile
""".split()

HEADER = '''/*
 * 本地图标集：替代 androidx.compose.material:material-icons-{extended,core}。
 *
 * 为什么自己维护：
 *   - material-icons-extended 打包 10661 个图标（debug dex +13.7MB / +23.5k 方法），
 *     本项目只用 46 个。debug 构建不跑 R8，未引用的图标一个都裁不掉。
 *   - material-icons-core 也带 50 个图标 x 5 种风格 = 250 个类（debug +515KB），
 *     我们只用到其中 11 个。
 *   - 两者都停在 1.7.8（Google 已冻结该 artifact），不会再有更新。
 *
 * 路径数据复制自 androidx compose material-icons 源码（Apache License 2.0）。
 * 本文件由 tools/gen_icons.py 生成，不要手改；新增图标改脚本里的 NEEDED 后重跑。
 *
 * 规格统一：24dp x 24dp，viewport 24 x 24（Material 系统图标标准）。
 */
package io.xlist.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.DefaultFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 图标风格容器。与 material-icons 的 Icons 结构对齐，
 * 所以调用点写法不变（Icons.Filled.Pause），只是 import 换成本包。
 */
object Icons {
    object Filled
    object AutoMirrored {
        object Filled
    }
}

/** 所有 Material 系统图标都是 24dp，viewport 24x24 */
@PublishedApi
internal const val MaterialIconDimension = 24f

@Suppress("DEPRECATION")
inline fun materialIcon(
    name: String,
    block: ImageVector.Builder.() -> ImageVector.Builder,
): ImageVector = materialIcon(name = name, autoMirror = false, block = block)

inline fun materialIcon(
    name: String,
    autoMirror: Boolean = false,
    block: ImageVector.Builder.() -> ImageVector.Builder,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = MaterialIconDimension.dp,
    defaultHeight = MaterialIconDimension.dp,
    viewportWidth = MaterialIconDimension,
    viewportHeight = MaterialIconDimension,
    autoMirror = autoMirror,
).block().build()

inline fun ImageVector.Builder.materialPath(
    fillAlpha: Float = 1f,
    strokeAlpha: Float = 1f,
    pathFillType: PathFillType = DefaultFillType,
    pathBuilder: PathBuilder.() -> Unit,
) = path(
    fill = SolidColor(Color.Black),
    fillAlpha = fillAlpha,
    stroke = null,
    strokeAlpha = strokeAlpha,
    strokeLineWidth = 1f,
    strokeLineCap = StrokeCap.Butt,
    strokeLineJoin = StrokeJoin.Bevel,
    strokeLineMiter = 1f,
    pathFillType = pathFillType,
    pathBuilder = pathBuilder,
)
'''


def fetch_sources(refresh: bool) -> dict[str, Path]:
    """下载并解包 sources jar 到 .gradle/icon-sources（可缓存复用）。"""
    CACHE.mkdir(parents=True, exist_ok=True)
    roots: dict[str, Path] = {}

    for kind, url in ARTIFACTS.items():
        jar = CACHE / f"{kind}-{VERSION}-sources.jar"
        root = CACHE / kind

        if refresh or not jar.exists():
            print(f"下载 {kind} sources ({VERSION})…", file=sys.stderr)
            with urllib.request.urlopen(url) as resp:
                jar.write_bytes(resp.read())

        if refresh or not root.exists():
            root.mkdir(parents=True, exist_ok=True)
            with zipfile.ZipFile(jar) as zf:
                zf.extractall(root)

        # 源码 jar 里路径是 commonMain/androidx/compose/material/icons
        base = root / "commonMain/androidx/compose/material/icons"
        if not base.exists():
            raise SystemExit(f"解包后找不到图标源码目录: {base}")
        roots[kind] = base

    return roots


def locate(roots: dict[str, Path], full: str) -> Path:
    variant, name = full.rsplit(".", 1)
    sub = "automirrored/filled" if variant == "AutoMirrored.Filled" else "filled"
    # core 只含 50 个常用图标，其余在 extended 里
    for kind in ("core", "ext"):
        p = roots[kind] / sub / f"{name}.kt"
        if p.exists():
            return p
    raise SystemExit(f"图标不存在（core/extended 都没有）: {full}")


def extract(path: Path) -> tuple[str, bool, str]:
    """从图标源码里抠出 materialIcon(...) { ... } 的 lambda 体（括号配平）。"""
    s = path.read_text()
    head = s[s.index("materialIcon("):]

    m = re.search(r'name\s*=\s*"([^"]*)"', head)
    if not m:
        raise SystemExit(f"图标源码里找不到 name: {path}")
    nm = m.group(1)

    am = bool(re.search(r"autoMirror\s*=\s*true", head[: head.index(")")]))

    j = head.index("{")
    depth, k = 0, j
    while True:
        if head[k] == "{":
            depth += 1
        elif head[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return nm, am, head[j + 1 : k].strip("\n")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--refresh", action="store_true", help="强制重新下载 sources jar")
    args = ap.parse_args()

    roots = fetch_sources(args.refresh)

    out = [HEADER]
    for full in NEEDED:
        variant, name = full.rsplit(".", 1)
        nm, am, body = extract(locate(roots, full))
        receiver = "Icons.AutoMirrored.Filled" if variant == "AutoMirrored.Filled" else "Icons.Filled"
        var = "_" + name[0].lower() + name[1:] + ("Am" if variant == "AutoMirrored.Filled" else "")
        am_arg = ", autoMirror = true" if am else ""
        out.append(f"""
val {receiver}.{name}: ImageVector
    get() = {var} ?: materialIcon(name = "{nm}"{am_arg}) {{
{body}
    }}.also {{ {var} = it }}

private var {var}: ImageVector? = null
""")

    src = "\n".join(out)
    DEST.parent.mkdir(parents=True, exist_ok=True)
    DEST.write_text(src)
    print(f"wrote {DEST.relative_to(REPO_ROOT)}: {len(src)} chars, {src.count('private var')} icons")


if __name__ == "__main__":
    main()
