// Copyright (c) 2026 Fancy (zyfzsi) <https://github.com/zyfzsi/NinebotDash>
// SPDX-License-Identifier: GPL-3.0-only
// Licensed under the GNU General Public License v3.0 with additional terms under Section 7 (see NOTICE).

package com.zyfzsi.ninebotdash.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zyfzsi.ninebotdash.core.stream.NinebotDashboardModel
import com.zyfzsi.ninebotdash.core.telemetry.DashboardBrand
import com.zyfzsi.ninebotdash.core.telemetry.NitroSensitivity
import com.zyfzsi.ninebotdash.core.telemetry.NitroTriggerMode
import com.zyfzsi.ninebotdash.core.whatsnew.WhatsNewCatalog
import com.zyfzsi.ninebotdash.service.DashboardUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: DashboardUiState,
    onDismiss: () -> Unit,
    onOpenBleSettings: () -> Unit,
    onOpenControllerSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenNavigationSettings: () -> Unit,
    onManualTargetIpChange: (String) -> Unit,
    onDashboardModelChange: (NinebotDashboardModel) -> Unit,
    onTargetFpsChange: (Int) -> Unit,
    onKeepAliveChange: (Boolean) -> Unit,
    onAntiPreemptChange: (Boolean) -> Unit,
    onAutoCastOnP2pChange: (Boolean) -> Unit,
    onImuFusionChange: (Boolean) -> Unit,
    onGpsLagChange: (Double) -> Unit,
    onMaxScaleChange: (Double) -> Unit,
    onPreferBleChange: (Boolean) -> Unit,
    onKeepoutGuidesChange: (Boolean) -> Unit,
    onWeatherAlertChange: (Boolean) -> Unit,
    onNitroEnabledChange: (Boolean) -> Unit,
    onNitroModeChange: (NitroTriggerMode) -> Unit,
    onNitroSensitivityChange: (NitroSensitivity) -> Unit,
    onNitroCooldownChange: (Boolean) -> Unit,
    onHttpPortChange: (Int) -> Unit,
    onRestartHttp: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    onShowWhatsNew: () -> Unit,
    onShowWelcomeNotice: () -> Unit
) {
    var ipDraft by remember(state.manualTargetIp) { mutableStateOf(state.manualTargetIp) }
    var portDraft by remember(state.httpPort) { mutableStateOf(state.httpPort.toString()) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isZeeho = state.dashboardModel.brand == DashboardBrand.ZEEHO

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DashColors.BgObsidian
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "设置",
                color = DashColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
            )

            // ── Feature hubs ────────────────────────────────────────────────
            SectionHeader("功能")
            GroupCard {
                ListRow(
                    title = "高德骑行导航",
                    subtitle = if (state.amapKeyConfigured) "已配置 Key，${state.navTravelMode.displayName}" else "尚未配置高德 Key",
                    icon = Icons.Default.Navigation,
                    iconTint = DashColors.Cyan,
                    onClick = onOpenNavigationSettings
                )
                RowDivider()
                ListRow(
                    title = "电量与电压",
                    subtitle = state.resolvedBattery.summaryText,
                    icon = Icons.Default.BatteryChargingFull,
                    iconTint = DashColors.Green,
                    onClick = onOpenBatterySettings
                )
                if (!isZeeho) {
                    RowDivider()
                    ListRow(
                        title = "九号车辆蓝牙",
                        subtitle = if (state.hasValidBleCredentials) "已导入凭证，${state.bleState.statusText}" else "车辆 SN、离线凭证与车型",
                        icon = Icons.Default.Bluetooth,
                        iconTint = DashColors.Blue,
                        onClick = onOpenBleSettings
                    )
                }
                RowDivider()
                ListRow(
                    title = "外接控制器",
                    subtitle = if (state.externalControllerConfig.enabled) {
                        "${state.externalControllerConfig.kind.displayName}，${state.controllerState.statusText}"
                    } else if (isZeeho) {
                        "未启用"
                    } else {
                        "未启用（可与九号蓝牙同时连接）"
                    },
                    icon = Icons.Default.Memory,
                    iconTint = DashColors.Purple,
                    onClick = onOpenControllerSettings
                )
            }

            // ── Dashboard & streaming ───────────────────────────────────────
            SectionHeader("仪表与投屏")
            GroupCard {
                LabeledBlock(label = "仪表尺寸", hint = state.dashboardModel.specSummary) {
                    ChipRow(
                        options = listOf(
                            NinebotDashboardModel.FIVE_INCH to "5 寸",
                            NinebotDashboardModel.FOUR_THREE_INCH to "4.3 寸",
                            NinebotDashboardModel.SEVEN_INCH to "7 寸",
                            NinebotDashboardModel.ZEEHO_SIX_TWO_INCH to "极核 6.2\"",
                            NinebotDashboardModel.ZEEHO_AE3_FIVE_INCH to "极核 AE3"
                        ),
                        selected = state.dashboardModel,
                        onSelect = onDashboardModelChange
                    )
                }
                RowDivider(startInset = 16.dp)
                LabeledBlock(
                    label = if (state.dashboardModel.brand == com.zyfzsi.ninebotdash.core.telemetry.DashboardBrand.ZEEHO) "极核仪表地址" else "热点模式仪表地址",
                    hint = if (state.dashboardModel.brand == com.zyfzsi.ninebotdash.core.telemetry.DashboardBrand.ZEEHO) {
                        "默认 ${state.dashboardModel.defaultIp}，连上极核 Wi-Fi 后支持自动查找，一般无需修改"
                    } else {
                        "默认 ${state.dashboardModel.defaultIp}，一般无需修改"
                    }
                ) {
                    OutlinedTextField(
                        value = ipDraft,
                        onValueChange = {
                            ipDraft = it
                            onManualTargetIpChange(it)
                        },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = DashColors.TextPrimary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = DashShapes.Small,
                        colors = dashTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                RowDivider(startInset = 16.dp)
                LabeledBlock(
                    label = "画面帧率",
                    hint = when (state.dashboardModel) {
                        NinebotDashboardModel.FOUR_THREE_INCH -> "4.3 寸仪表最高自动限制为 10 FPS"
                        NinebotDashboardModel.SEVEN_INCH -> "7 寸仪表最高自动限制为 25 FPS"
                        NinebotDashboardModel.FIVE_INCH -> "推荐 15 FPS，延迟最低"
                        NinebotDashboardModel.ZEEHO_SIX_TWO_INCH -> "极核 6.2 寸支持最高 60 FPS（常用 25 / 30 FPS，可切换 60 FPS 测试）"
                        NinebotDashboardModel.ZEEHO_AE3_FIVE_INCH -> "极核 AE3 支持最高 60 FPS（推荐 30 FPS；1600×770 原生渲染）"
                    }
                ) {
                    ChipRow(
                        options = state.dashboardModel.availableFpsOptions.map { it to "$it" },
                        selected = state.targetFps,
                        onSelect = onTargetFpsChange
                    )
                    if (state.dashboardModel.brand == com.zyfzsi.ninebotdash.core.telemetry.DashboardBrand.ZEEHO) {
                        if (state.targetFps >= 60) {
                            InlineWarning("60 FPS 为极核实验高帧率，实际帧率取决于仪表拉帧上限与 Wi-Fi 稳定性。")
                        }
                    } else if (state.targetFps > 15) {
                        InlineWarning("高于 15 FPS 会明显增加仪表画面与车速显示延迟，建议切回 15。")
                    }
                }
                RowDivider(startInset = 16.dp)
                SwitchRow(
                    title = "锁屏后台保活",
                    subtitle = "息屏装兜骑行时保持仪表画面不断连",
                    icon = Icons.Default.PhonelinkLock,
                    iconTint = DashColors.Cyan,
                    checked = state.keepAliveEnabled,
                    onCheckedChange = onKeepAliveChange
                )
                if (!isZeeho && state.hasEverConnectedBle) {
                    RowDivider()
                    SwitchRow(
                        title = "自动连接车辆并投屏",
                        subtitle = if (state.hasValidBleCredentials) {
                            "打开应用后自动连接车辆蓝牙与仪表并开始投屏（手动停止后本次不再触发）"
                        } else {
                            "需先在蓝牙设置中导入有效离线凭证"
                        },
                        icon = Icons.Default.PlayCircle,
                        iconTint = DashColors.Green,
                        accent = DashColors.Green,
                        checked = state.autoConnectAndCastOnP2p,
                        onCheckedChange = onAutoCastOnP2pChange
                    )
                }
                RowDivider()
                SwitchRow(
                    title = "防官方投屏抢屏",
                    subtitle = "停车时保持画面持续刷新，避免后台「九号出行」抢回画面",
                    icon = Icons.Default.Shield,
                    iconTint = DashColors.Amber,
                    checked = state.antiPreemptKeepalive,
                    onCheckedChange = onAntiPreemptChange
                )
                RowDivider()
                ListRow(
                    title = "后台定位权限",
                    subtitle = when {
                        state.hasBackgroundLocationPermission -> "已授予「始终允许」，锁屏骑行 GPS 持续稳定"
                        state.hasFineLocationPermission -> "当前仅「使用时允许」，点此设为「始终允许」防止锁屏断流"
                        else -> "尚未授予定位权限，点此按步骤开启「始终允许」"
                    },
                    icon = Icons.Default.LocationOn,
                    iconTint = if (state.hasBackgroundLocationPermission) DashColors.Green else DashColors.Amber,
                    onClick = onRequestBackgroundLocation,
                    showChevron = false
                ) {
                    Text(
                        text = if (state.hasBackgroundLocationPermission) "已始终允许" else "去设置",
                        color = if (state.hasBackgroundLocationPermission) DashColors.Green else DashColors.Amber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                RowDivider()
                ListRow(
                    title = "关闭电池优化",
                    subtitle = "前往系统设置，防止后台被杀",
                    icon = Icons.Default.BatteryAlert,
                    iconTint = DashColors.Red,
                    onClick = onOpenBatteryOptimization,
                    showChevron = false
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = DashColors.TextTertiary, modifier = Modifier.size(18.dp))
                }
            }

            // ── Data source & gauge ─────────────────────────────────────────
            SectionHeader("测速与表盘")
            GroupCard {
                if (!isZeeho) {
                    SwitchRow(
                        title = "优先使用车辆蓝牙数据",
                        subtitle = "连上车辆蓝牙后，用车辆车速与电量替代手机测速",
                        icon = Icons.Default.Bluetooth,
                        iconTint = DashColors.Blue,
                        checked = state.preferBleTelemetry,
                        onCheckedChange = onPreferBleChange
                    )
                    RowDivider()
                }
                SwitchRow(
                    title = "车速灵敏度优化",
                    subtitle = "融合手机惯导，让起步、刹车时车速更跟手（推荐）",
                    icon = Icons.Default.Sensors,
                    iconTint = DashColors.Cyan,
                    checked = state.imuFusionEnabled,
                    onCheckedChange = onImuFusionChange
                )
                if (state.imuFusionEnabled) {
                    LabeledBlock(label = "加速跟手度", hint = null, startPadding = 64.dp) {
                        ChipRow(
                            options = listOf(0.8 to "轻度", 1.4 to "标准", 2.0 to "激进"),
                            selected = state.gpsLagCompensationSec,
                            onSelect = onGpsLagChange
                        )
                    }
                }
                RowDivider(startInset = 16.dp)
                LabeledBlock(label = "速度表满刻度（km/h）", hint = null) {
                    ChipRow(
                        options = listOf(60.0 to "60", 80.0 to "80", 100.0 to "100", 120.0 to "120"),
                        selected = state.maxScaleKmh,
                        onSelect = onMaxScaleChange
                    )
                }
                RowDivider(startInset = 16.dp)
                SwitchRow(
                    title = "下雨天气提醒",
                    subtitle = "填了高德 Key 时，每 15 分钟用当前位置查一次高德天气，要下雨时仪表顶部弹提示",
                    icon = Icons.Default.Warning,
                    iconTint = DashColors.Cyan,
                    checked = state.weatherAlertEnabled,
                    onCheckedChange = onWeatherAlertChange
                )
                RowDivider(startInset = 16.dp)
                SwitchRow(
                    title = "氮气加速特效",
                    subtitle = "触发原厂氮气或满把爆发加速时，全表盘叠加紫色线条穿梭与双侧爆闪",
                    icon = Icons.Default.Bolt,
                    iconTint = DashColors.Purple,
                    accent = DashColors.Purple,
                    checked = state.nitroEnabled,
                    onCheckedChange = onNitroEnabledChange
                )
                if (state.nitroEnabled) {
                    LabeledBlock(label = "氮气触发方式", hint = state.nitroMode.displayName, startPadding = 64.dp) {
                        ChipRow(
                            options = NitroTriggerMode.entries.map { it to it.shortLabel },
                            selected = state.nitroMode,
                            onSelect = onNitroModeChange
                        )
                    }
                    if (state.nitroMode != NitroTriggerMode.FACTORY_ONLY) {
                        SwitchRow(
                            title = "算法氮气蓄力冷却",
                            subtitle = if (state.nitroAlgorithmCooldownEnabled) {
                                "满管约喷 5 秒，巡航/回收自动回充（耗尽冷却）"
                            } else {
                                "已关闭冷却：每次猛加速即刻无限触发紫色穿梭"
                            },
                            icon = Icons.Default.LocalFireDepartment,
                            iconTint = DashColors.Purple,
                            accent = DashColors.Purple,
                            checked = state.nitroAlgorithmCooldownEnabled,
                            onCheckedChange = onNitroCooldownChange
                        )
                        LabeledBlock(label = "算法触发灵敏度", hint = null, startPadding = 64.dp) {
                            ChipRow(
                                options = NitroSensitivity.entries.map { it to it.shortLabel },
                                selected = state.nitroSensitivity,
                                onSelect = onNitroSensitivityChange
                            )
                        }
                    }
                }
                RowDivider(startInset = 16.dp)
                SwitchRow(
                    title = "显示遮挡区参考框",
                    subtitle = "用于核对仪表顶部与右上角原生状态栏的避让区域",
                    icon = Icons.Default.CropFree,
                    iconTint = DashColors.TextSecondary,
                    checked = state.drawKeepoutGuides,
                    onCheckedChange = onKeepoutGuidesChange
                )
            }

            // ── Web preview ─────────────────────────────────────────────────
            SectionHeader("网页预览服务")
            GroupCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = portDraft,
                        onValueChange = { portDraft = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("服务端口") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = DashShapes.Small,
                        colors = dashTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    PillButton(
                        text = "应用并重启",
                        onClick = {
                            portDraft.toIntOrNull()?.let { onHttpPortChange(it) }
                            onRestartHttp()
                        }
                    )
                }
            }

            // ── About ───────────────────────────────────────────────────────
            SectionHeader("关于")
            GroupCard {
                ListRow(
                    title = "版本",
                    icon = Icons.Default.Info,
                    iconTint = DashColors.TextSecondary,
                    showChevron = false
                ) {
                    Text(state.appVersionLabel, color = DashColors.TextSecondary, fontSize = 13.sp)
                }
                RowDivider()
                ListRow(
                    title = "检查更新",
                    subtitle = state.updateCheck.statusText,
                    subtitleColor = if (state.updateCheck.isUpdateAvailable) DashColors.Cyan else DashColors.TextSecondary,
                    icon = Icons.Default.SystemUpdate,
                    iconTint = DashColors.Cyan,
                    onClick = if (state.updateCheck.isChecking) null else onCheckForUpdates,
                    showChevron = false
                ) {
                    if (state.updateCheck.isUpdateAvailable) {
                        PillButton("下载", onOpenReleasesPage)
                    } else {
                        PillButton(
                            if (state.updateCheck.isChecking) "检查中…" else "检查",
                            onCheckForUpdates,
                            filled = false,
                            enabled = !state.updateCheck.isChecking
                        )
                    }
                }
                RowDivider()
                ListRow(
                    title = "GitHub 发布页",
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    iconTint = DashColors.TextSecondary,
                    onClick = onOpenReleasesPage
                )
                RowDivider()
                ListRow(
                    title = "本次更新内容",
                    subtitle = "${WhatsNewCatalog.current.versionBadge} 社区致谢与新功能",
                    icon = Icons.Default.AutoAwesome,
                    iconTint = DashColors.Purple,
                    onClick = onShowWhatsNew
                )
                RowDivider()
                ListRow(
                    title = "免费声明与使用步骤",
                    icon = Icons.Default.Lock,
                    iconTint = DashColors.Amber,
                    onClick = onShowWelcomeNotice
                )
                RowDivider()
                ListRow(
                    title = "本机地址",
                    icon = Icons.Default.Sensors,
                    iconTint = DashColors.TextSecondary,
                    showChevron = false
                ) {
                    Text(state.localIp, color = DashColors.TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/** A titled block inside a [GroupCard] for controls that don't fit a single row. */
@Composable
private fun LabeledBlock(
    label: String,
    hint: String?,
    startPadding: androidx.compose.ui.unit.Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = startPadding, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, color = DashColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        content()
        if (!hint.isNullOrBlank()) {
            Text(hint, color = DashColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun InlineWarning(text: String) {
    Surface(
        color = DashColors.Amber.copy(alpha = 0.12f),
        shape = DashShapes.Small,
        border = BorderStroke(1.dp, DashColors.Amber.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Warning, null, tint = DashColors.Amber, modifier = Modifier.size(16.dp))
            Text(text, color = DashColors.Amber, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
internal fun dashTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = DashColors.Cyan,
    unfocusedBorderColor = androidx.compose.ui.graphics.Color(0x26FFFFFF),
    focusedContainerColor = DashColors.BgObsidian,
    unfocusedContainerColor = DashColors.BgObsidian,
    cursorColor = DashColors.Cyan,
    focusedLabelColor = DashColors.Cyan,
    unfocusedLabelColor = DashColors.TextSecondary
)
