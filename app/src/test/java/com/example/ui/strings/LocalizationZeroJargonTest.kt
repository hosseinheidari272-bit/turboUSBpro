package com.example.ui.strings

import com.example.model.AppLanguage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizationZeroJargonTest {

    private val bannedJargonTerms = listOf(
        "SOCKS5",
        "HTTP CONNECT",
        "VpnService",
        "RNDIS",
        "ADB",
        "TCP_NODELAY",
        "SO_RCVBUF",
        "MTU",
        "CIDR",
        "Loopback",
        "WakeLock",
        "TTL",
        "HKCU",
    )

    @Test
    fun `main Persian and English UI strings contain zero technical jargon and no blanks`() {
        listOf(AppLanguage.PERSIAN, AppLanguage.ENGLISH).forEach { language ->
            val strings = AppStrings.mainFor(language)
            val allTexts = listOf(
                strings.appTitle,
                strings.languageToggleLabel,
                strings.permissionsBadgeDesc,
                strings.technicalDrawerDesc,
                strings.usbConnected,
                strings.usbDisconnected,
                strings.phoneVpnDetectedPill,
                strings.phoneVpnOffPill,
                strings.autoSwitchVpnNotice,
                strings.gatewayTitle,
                strings.gatewaySubtitle,
                strings.securityBannerTitle,
                strings.securityBannerBody,
                strings.notifPermTitle,
                strings.notifPermDesc,
                strings.notifPermAction,
                strings.speedPermTitle,
                strings.speedPermDesc,
                strings.speedPermAction,
                strings.batteryPermTitle,
                strings.batteryPermDesc,
                strings.batteryPermAction,
                strings.usbPrepTitle,
                strings.usbPrepGuide,
                strings.openUsbTetheringBtn,
                strings.openDevOptionsBtn,
                strings.grantedBadge,
                strings.enterDashboardBtn,
                strings.enterLaterNote,
                strings.skipForNowBtn,
                strings.liveSpeedLabel,
                strings.unitMbPerSec,
                strings.peakSpeedLabel,
                strings.transferredLabel,
                strings.sessionTimeLabel,
                strings.activeStreamsLabel,
                strings.idleChartHint,
                strings.speedHealthyTip,
                strings.speedBottleneckTip,
                strings.scenarioSelectorTitle,
                strings.scenarioLaptopTitle,
                strings.scenarioLaptopSubtitle,
                strings.scenarioLaptopTetherBtn,
                strings.scenarioPhoneTitle,
                strings.scenarioPhoneSubtitle,
                strings.scenarioDoubleTitle,
                strings.scenarioDoubleSubtitle,
                strings.scenarioDoubleReadyBadge,
                strings.scenarioDoubleWaitingBadge,
                strings.fairShareTitle,
                strings.fairShareDesc,
                strings.fairShareStartBtn,
                strings.fairShareActiveBtn,
                strings.fullLaptopTitle,
                strings.fullLaptopDesc,
                strings.fullLaptopStartBtn,
                strings.fullLaptopActiveBtn,
                strings.dataSaverBtn,
                strings.dataSaverHelper,
                strings.whitelistExpanderTitle,
                strings.whitelistSelectedCount(0),
                strings.whitelistSelectedCount(2),
                strings.whitelistSearchHint,
                strings.whitelistEmptyHint,
                strings.disableAllBtn,
                strings.disableAllCaption,
                strings.idleStateReadyCaption,
                strings.laptopCompanionTitle,
                strings.laptopCompanionSubtitle,
                strings.directMethodTitle,
                strings.directMethodDesc,
                strings.directMethodBtn,
                strings.tunnelMethodTitle,
                strings.tunnelMethodDesc,
                strings.tunnelMethodBtn,
                strings.shareBatchChooserTitle,
                strings.shareBatchAction,
            )

            allTexts.forEach { text ->
                assertTrue("Expected non-blank localized string in $language", text.isNotBlank())
                bannedJargonTerms.forEach { jargon ->
                    val pattern = Regex("\\b${Regex.escape(jargon)}\\b", RegexOption.IGNORE_CASE)
                    assertFalse(
                        "Found banned technical jargon '$jargon' in $language main UI string: $text",
                        pattern.containsMatchIn(text),
                    )
                }
            }
        }
    }
}
