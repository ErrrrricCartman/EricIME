"""把 git 里的符号链接换成 Windows 下普通用户能用的形式。

背景：这台电脑不允许普通用户创建符号链接，克隆时用了 core.symlinks=false，
git 会把每个符号链接检出成一个小文本文件，内容是链接目标路径。
本脚本遍历主仓库和所有子模块，把这些文本文件替换成：
  - 目标是目录 -> 目录联接（junction，mklink /J，不需要管理员）
  - 目标是文件 -> 文件副本
并对替换过的路径设置 skip-worktree，避免它们出现在 git status 里。

用法（在 fcitx5-android 根目录的上一级运行即可）：
    python -I scripts/fix_symlinks.py fcitx5-android
上游更新或重新 checkout 后再跑一次即可，脚本可重复执行。
"""

import os
import shutil
import subprocess
import sys


def git(repo, *args):
    return subprocess.run(
        ["git", "-C", repo, *args], check=True, capture_output=True, text=True, encoding="utf-8"
    ).stdout


def list_repos(root):
    repos = [root]
    out = git(root, "submodule", "foreach", "--quiet", "--recursive", "echo $displaypath")
    repos += [os.path.join(root, p.strip()) for p in out.splitlines() if p.strip()]
    return repos


def list_links(repo):
    out = git(repo, "ls-files", "-s")
    links = []
    for line in out.splitlines():
        meta, path = line.split("\t", 1)
        if meta.split()[0] == "120000":
            links.append(path)
    return links


def link_target(repo, path):
    # 链接目标存在 git 对象里，比读工作区文件更可靠（工作区可能已被替换过）
    return git(repo, "cat-file", "-p", f":{path}").strip()


def is_junction(path):
    try:
        return bool(os.readlink(path))
    except (OSError, ValueError):
        return False


def replace(repo, path, target):
    link_abs = os.path.normpath(os.path.join(repo, path))
    target_abs = os.path.normpath(os.path.join(os.path.dirname(link_abs), target))
    if not os.path.exists(target_abs):
        return "missing"
    if os.path.isdir(target_abs):
        if is_junction(link_abs):
            return "ok"
        if os.path.isfile(link_abs):
            os.remove(link_abs)
        elif os.path.isdir(link_abs):
            shutil.rmtree(link_abs)
        subprocess.run(["cmd", "/c", "mklink", "/J", link_abs, target_abs],
                       check=True, capture_output=True)
        return "junction"
    # 目标是文件：只有目标本身已不再是占位文本时才复制
    if os.path.isfile(link_abs) and os.path.getsize(link_abs) == os.path.getsize(target_abs):
        with open(link_abs, "rb") as a, open(target_abs, "rb") as b:
            if a.read() == b.read():
                return "ok"
    if os.path.isdir(link_abs):
        shutil.rmtree(link_abs)
    shutil.copyfile(target_abs, link_abs)
    return "copy"


def main():
    root = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else "fcitx5-android")
    pending = []
    for repo in list_repos(root):
        for path in list_links(repo):
            pending.append((repo, path, link_target(repo, path)))

    stats = {}
    # 链接可能指向另一个链接，最多迭代几轮直到全部落地
    for _ in range(5):
        missing = []
        for repo, path, target in pending:
            result = replace(repo, path, target)
            stats[result] = stats.get(result, 0) + 1
            if result == "missing":
                missing.append((repo, path, target))
        if not missing or len(missing) == len(pending):
            pending = missing
            break
        pending = missing
        stats.pop("missing", None)

    for repo in list_repos(root):
        links = list_links(repo)
        if links:
            subprocess.run(["git", "-C", repo, "update-index", "--skip-worktree", *links],
                           check=True, capture_output=True)

    print("结果：", stats)
    for repo, path, target in pending:
        print(f"未处理（目标不存在）：{os.path.relpath(os.path.join(repo, path), root)} -> {target}")


if __name__ == "__main__":
    main()
