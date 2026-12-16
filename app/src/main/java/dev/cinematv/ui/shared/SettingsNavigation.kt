package dev.cinematv.ui.shared

import dev.cinematv.CinemaViewModel
import dev.cinematv.ConnectionAction
import dev.cinematv.Page
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.SettingsTarget

/** Opens a real settings task while keeping the page the user came from. */
fun CinemaViewModel.openSettingsTask(
    target: SettingsTarget,
    returnAnchor: SettingsReturnAnchor = page.toSettingsReturnAnchor()
) {
    openSettings(SettingsDestination(target.section, target, returnAnchor))
}

fun CinemaViewModel.openConnectionSettings() {
    openSettingsTask(SettingsTarget.SERVER_CONNECTION)
}

fun CinemaViewModel.followConnectionAction(action: ConnectionAction) {
    when (action) {
        ConnectionAction.EDIT_CONNECTION -> openSettingsTask(SettingsTarget.SERVER_CONNECTION)
        ConnectionAction.EDIT_SOURCES -> openSettingsTask(SettingsTarget.VOD_SOURCES)
        ConnectionAction.SEARCH -> navigate(Page.SEARCH)
        ConnectionAction.OPEN_LIVE -> navigate(Page.LIVE)
        ConnectionAction.WAIT -> Unit
    }
}

fun ConnectionAction.label(): String = when (this) {
    ConnectionAction.EDIT_CONNECTION -> "打开连接设置"
    ConnectionAction.EDIT_SOURCES -> "添加点播源"
    ConnectionAction.SEARCH -> "开始搜索"
    ConnectionAction.OPEN_LIVE -> "打开直播"
    ConnectionAction.WAIT -> "正在连接…"
}
