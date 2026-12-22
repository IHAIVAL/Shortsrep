package app.template.patches.youtube.settings

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile

internal const val EXTENSION_SETTINGS_CLASS = "Lapp/template/extension/ManhatanSettings;"

/**
 * File the Morphe settings patch reads add-on preferences from. It merges them into the
 * Morphe settings at the end of patching and then deletes the file.
 */
private const val ADD_ON_PREFERENCES_FILE = "morphe_addon_prefs.xml"
private const val ROOT_TAG = "morphe-add-on-preferences"

/**
 * Preferences are appended to the Morphe root screen, which puts them at the bottom.
 * Titles are plain text, since add-on preferences cannot reference resources of this bundle.
 */
private val SCREEN = """
    <screen>
        <PreferenceScreen
            android:key="manhatan_settings_screen"
            android:title="ManhatanPatch"
            android:summary="Shorts 사이드 패널, 영상 스크린샷">
            <SwitchPreference
                android:key="manhatan_shorts_side_panel"
                android:title="세로 화면 Shorts 사이드 패널"
                android:summaryOn="펼친 화면에서는 세로여도 댓글 등 패널이 옆으로 열립니다. 일반 영상 패널에도 적용될 수 있음 (앱 재시작 필요)"
                android:summaryOff="원래 동작 (세로에서는 아래에서 열림)"
                android:defaultValue="true" />
            <SwitchPreference
                android:key="manhatan_shorts_side_panel_left"
                android:title="Shorts 사이드 패널 왼쪽에 표시"
                android:summaryOn="패널이 왼쪽, 영상이 오른쪽 (댓글창 위 화살표 버튼으로도 전환)"
                android:summaryOff="패널이 오른쪽 (가로 화면과 같음)"
                android:dependency="manhatan_shorts_side_panel"
                android:defaultValue="true" />
            <SwitchPreference
                android:key="manhatan_shorts_side_panel_video_swipe"
                android:title="[실험] 댓글 연 채로 Shorts 넘기기"
                android:summaryOn="사이드 패널 옆 영상을 탭·스와이프할 수 있음 (아직 불안정)"
                android:summaryOff="꺼짐"
                android:dependency="manhatan_shorts_side_panel"
                android:defaultValue="false" />
            <SwitchPreference
                android:key="manhatan_screenshot_video"
                android:title="일반 영상 스크린샷 버튼"
                android:summaryOn="오버레이 버튼 열에 표시 (다음 영상부터 적용)"
                android:summaryOff="표시 안 함"
                android:defaultValue="true" />
            <SwitchPreference
                android:key="manhatan_screenshot_shorts"
                android:title="Shorts 스크린샷 버튼"
                android:summaryOn="오른쪽 버튼 열 맨 위에 표시"
                android:summaryOff="표시 안 함"
                android:defaultValue="true" />
            <SwitchPreference
                android:key="manhatan_screenshot_jpeg"
                android:title="JPEG로 저장"
                android:summaryOn="JPEG (용량 작음)"
                android:summaryOff="PNG (무손실)"
                android:defaultValue="false" />
            <EditTextPreference
                android:key="manhatan_screenshot_folder"
                android:title="저장 폴더"
                android:summary="Pictures 아래 폴더 이름 (기본: YouTube)"
                android:defaultValue="YouTube" />
            <SwitchPreference
                android:key="manhatan_debug_dump"
                android:title="디버그: 화면 구조 덤프 버튼"
                android:summaryOn="화면 위쪽 DUMP 버튼을 누르면 Download 폴더에 저장 (앱 재시작 필요)"
                android:summaryOff="꺼짐"
                android:defaultValue="false" />
        </PreferenceScreen>
    </screen>
""".trimIndent()

internal val manhatanSettingsPatch = patch {
    execute {
        val file = resourceFile(ADD_ON_PREFERENCES_FILE, false)

        if (!file.exists()) {
            file.writeText(
                """
                |<?xml version="1.0" encoding="utf-8"?>
                |<$ROOT_TAG xmlns:android="http://schemas.android.com/apk/res/android">
                |$SCREEN
                |</$ROOT_TAG>
                """.trimMargin()
            )
            return@execute
        }

        // Another add-on bundle declared preferences already. Add ours to the same file.
        val text = file.readText()
        if (text.contains("manhatan_settings_screen")) return@execute
        val closingTag = "</$ROOT_TAG>"
        file.writeText(text.replace(closingTag, "$SCREEN\n$closingTag"))
    }
}
