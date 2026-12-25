#!/usr/bin/env python3
"""Idempotently adapt apps/mobile (iOS 17+) to iOS 16.3 TrollStore.

Run after syncing upstream apps/mobile into this branch. Every replacement is
conditional so repeated runs are safe and upstream drift is reported.
"""
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MOBILE = ROOT / "apps/mobile"
CONFIG = ROOT / "ios16-config"
APP = MOBILE / "ChinaTextbookStudy"
WIDGET = MOBILE / "ChinaTextbookStudyWidget"

applied = {}
skipped = {}


def note(key, ok=True):
    d = applied if ok else skipped
    d[key] = d.get(key, 0) + 1


def replace_in(path: Path, old: str, new: str, key: str = None, count: int = 0):
    if not path.exists():
        note(key or str(path), False)
        return
    text = path.read_text(encoding="utf-8")
    if old not in text:
        note(key or str(path), False)
        return
    n = text.count(old) if count == 0 else min(count, text.count(old))
    path.write_text(text.replace(old, new, -1 if count == 0 else count), encoding="utf-8")
    note(key or str(path), True)


def copy_config(rel: str):
    src = CONFIG / rel
    dst = MOBILE / rel
    if src.exists():
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        note("config:" + rel, True)
    else:
        note("config:" + rel, False)


def main():
    assert MOBILE.is_dir(), f"missing {MOBILE}"
    for rel in [
        "project.yml",
        "TrollStore.entitlements",
        "ChinaTextbookStudy/DesignSystem/IOS16Compat.swift",
        "ChinaTextbookStudy/Services/UpdateChecker.swift",
    ]:
        copy_config(rel)

    swift_files = sorted(list(APP.rglob("*.swift")) + list(WIDGET.rglob("*.swift")))
    rect_re = re.compile(r"\.rect\(cornerRadius: ([^()]+)\)")
    onChange_re = re.compile(r"\.onChange\(of: ([^\n{}]+?)\) \{ (\w+), (\w+) in")

    for path in swift_files:
        text = path.read_text(encoding="utf-8")
        out = text

        out, n = rect_re.subn(r"RoundedRectangle(cornerRadius: \1)", out)
        if n: note("rect(cornerRadius:)", True)

        if path.name != "PathMapView.swift":
            out, n = onChange_re.subn(
                lambda m: f".onChange(of: {m.group(1)}) {{ {m.group(3)} in", out)
            if n: note("onChange(old,new)", True)
        else:
            # The two-arg onChange that uses `old` is migrated manually below.
            out = onChange_re.sub(
                lambda m: f".onChange(of: {m.group(1)}) {{ {m.group(3)} in"
                if m.group(2) == "_" else m.group(0), out)

        out, n = re.subn(r"(?<!Compat)ContentUnavailableView\(",
                         "CompatContentUnavailableView(", out)
        if n:
            note("ContentUnavailableView", True)

        for old, new, key in [
            (".presentationBackground(.clear)", ".compatClearPresentationBackground()", "presentationBackground"),
            (".symbolEffect(.pulse, options: .repeating, isActive: !reduceMotion)",
             ".compatPulseEffect(active: !reduceMotion)", "symbolEffect"),
            (".scrollBounceBehavior(.basedOnSize)", ".compatScrollBounceBasedOnSize()", "scrollBounceBehavior"),
            ("AVAudioApplication.shared.recordPermission", "AVAudioSession.sharedInstance().recordPermission", "AVAudioApplication.permission"),
            ("await AVAudioApplication.requestRecordPermission()",
             "await withCheckedContinuation { continuation in\n"
             "                AVAudioSession.sharedInstance().requestRecordPermission { continuation.resume(returning: $0) }\n"
             "            }", "AVAudioApplication.request"),
            ("AccessibilityNotification.Announcement(notice.message).post()",
             "UIAccessibility.post(notification: .announcement, argument: notice.message)", "AccessibilityNotification"),
            (".foregroundStyle(DuoColors.inkSofter)\n        )",
             ".foregroundColor(DuoColors.inkSofter)\n        )", "TextField.prompt"),
        ]:
            if old in out:
                n = out.count(old)
                out = out.replace(old, new)
                note(key, True)

        if out != text:
            path.write_text(out, encoding="utf-8")

    # Targeted structural changes.
    path_map = APP / "Components/PathMapView.swift"
    if path_map.exists() and "previousCurrent" not in path_map.read_text(encoding="utf-8"):
        replace_in(path_map,
                   "    @State private var selectedIndex: Int?\n",
                   "    @State private var selectedIndex: Int?\n    @State private var previousCurrent: Int?\n",
                   "PathMapView.state")
    replace_in(APP / "Components/PathMapView.swift",
               "                .onAppear {\n                    if let current, current > 1 { scroll(proxy, to: current, animated: false) }\n                }\n"
               "                .onChange(of: current) { old, new in\n",
               "                .onAppear {\n                    previousCurrent = current\n"
               "                    if let current, current > 1 { scroll(proxy, to: current, animated: false) }\n                }\n"
               "                .onChange(of: current) { new in\n                    let old = previousCurrent\n                    previousCurrent = new\n",
               "PathMapView.onChange")
    replace_in(APP / "Components/PathMapView.swift",
               "            .onChange(of: active) { _, isActive in",
               "            .onChange(of: active) { isActive in", "PathMapView.active")

    replace_in(APP / "Features/Lesson/QuestionViews.swift",
               "                                            let center = CGPoint(x: frame.size.width / 2, y: frame.size.height / 2)\n"
               "                                            let visible = frame.bounds(of: .scrollView)?.contains(center) == true\n",
               "                                            let rect = frame.frame(in: .named(\"questionScroll\"))\n"
               "                                            let visible = rect.midY >= 0 && rect.midY <= geometry.size.height\n",
               "QuestionViews.bounds")
    replace_in(APP / "Features/Lesson/QuestionViews.swift",
               "            .scrollDismissesKeyboard(.interactively)\n            .onAppear { readingPrompt = true }",
               "            .scrollDismissesKeyboard(.interactively)\n            .coordinateSpace(name: \"questionScroll\")\n            .onAppear { readingPrompt = true }",
               "QuestionViews.coordinateSpace")
    replace_in(APP / "Features/Lesson/QuestionViews.swift",
               "            .foregroundStyle(DuoColors.ink)\n            .lineSpacing(5)\n            .frame(maxWidth: .infinity, alignment: .leading)",
               "            .foregroundStyle(DuoColors.ink)\n            .multilineTextAlignment(.leading)\n            .lineLimit(nil)\n"
               "            .fixedSize(horizontal: false, vertical: true)\n            .lineSpacing(5)\n"
               "            .frame(maxWidth: .infinity, alignment: .leading)",
               "QuestionViews.prompt")

    replace_in(APP / "Features/Review/ReviewView.swift",
               "            .overlay {\n                RoundedRectangle(cornerRadius: Radius.card)\n"
               "                    .fill(active ? tint.opacity(0.08) : .clear)\n"
               "                    .strokeBorder(active ? tint : DuoColors.border, lineWidth: 2)\n            }",
               "            .overlay {\n                RoundedRectangle(cornerRadius: Radius.card)\n"
               "                    .fill(active ? tint.opacity(0.08) : Color.clear)\n            }\n"
               "            .overlay {\n                RoundedRectangle(cornerRadius: Radius.card)\n"
               "                    .stroke(active ? tint : DuoColors.border, lineWidth: 2)\n            }",
               "ReviewView.overlay")

    replace_in(APP / "Features/Book/DownloadCenter.swift",
               "            .toolbar {\n                ToolbarItem(placement: .confirmationAction) {\n"
               "                    Button(\"完成\") { dismiss() }.accessibilityIdentifier(\"downloads-done\")\n"
               "                }\n            }",
               "            .navigationBarItems(trailing: Button(\"完成\") { dismiss() }.accessibilityIdentifier(\"downloads-done\"))",
               "DownloadCenter.toolbar")
    replace_in(APP / "Features/Book/DownloadCenter.swift",
               ".searchable(text: $query, isPresented: $searching, placement: .navigationBarDrawer(displayMode: .always), prompt: \"搜索课本、年级或学科\")",
               ".searchable(text: $query, prompt: \"搜索课本、年级或学科\")", "DownloadCenter.searchable")
    replace_in(APP / "Features/Reading/PassageReaderView.swift",
               ".searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always),\n                    prompt: \"搜索标题或正文\")",
               ".searchable(text: $search, prompt: \"搜索标题或正文\")", "PassageReader.searchable")

    replace_in(WIDGET / "StreakWidget.swift",
               "        StaticConfiguration(kind: kind, provider: StreakProvider()) { entry in\n"
               "            StreakWidgetEntryView(entry: entry)\n"
               "                .containerBackground(for: .widget) {\n"
               "                    Color(uiColor: .systemBackground)\n"
               "                }\n        }",
               "        StaticConfiguration(kind: kind, provider: StreakProvider()) { entry in\n"
               "            if #available(iOS 17.0, *) {\n"
               "                StreakWidgetEntryView(entry: entry)\n"
               "                    .containerBackground(for: .widget) {\n"
               "                        Color(uiColor: .systemBackground)\n"
               "                    }\n"
               "            } else {\n"
               "                StreakWidgetEntryView(entry: entry)\n"
               "                    .background(Color(uiColor: .systemBackground))\n"
               "            }\n        }",
               "Widget.containerBackground")

    replace_in(APP / "App/RootView.swift",
               "        .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in\n"
               "            progressStore.refreshForNow()\n        }\n    }",
               "        .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in\n"
               "            progressStore.refreshForNow()\n        }\n"
               "        .task { await UpdateChecker.shared.check() }\n"
               "        .alert(\"发现新版本\", isPresented: Binding(\n"
               "            get: { UpdateChecker.shared.available != nil },\n"
               "            set: { if !$0 { UpdateChecker.shared.available = nil } }\n"
               "        )) {\n"
               "            Button(\"稍后\", role: .cancel) {}\n"
               "            Button(\"前往更新\") { UpdateChecker.shared.openUpdatePage() }\n"
               "        } message: {\n"
               "            if let info = UpdateChecker.shared.available {\n"
               "                Text(\"新版本 \\(info.version) (\\(info.build)) 已发布。\\(info.notes ?? \"\")\\n下载 IPA 后请在「文件」中分享给 TrollStore 安装。\")\n"
               "            }\n        }\n    }",
               "RootView.updateChecker")

    print("iOS 16.3 compat applied:", applied)
    print("skipped (already applied or upstream drift):", skipped)


if __name__ == "__main__":
    main()
