package com.sahil.mipurifier.ui.theme

import androidx.compose.ui.graphics.Color
import com.sahil.mipurifier.protocol.AqiBandId
import com.sahil.mipurifier.protocol.AqiBandMeta

// Warm Limestone Paper light palette (harmonized around PM2.5/AQI chart pigments)
val primaryLight = Color(0xFF1C1E22)
val onPrimaryLight = Color(0xFFFFFFFF)
val primaryContainerLight = Color(0xFFE7E5DE)
val onPrimaryContainerLight = Color(0xFF1C1E22)
val secondaryLight = Color(0xFF575B62)
val secondaryContainerLight = Color(0xFFE7E5DE)
val onSecondaryContainerLight = Color(0xFF1C1E22)
val backgroundLight = Color(0xFFF5F4F0)
val surfaceLight = Color(0xFFFFFFFF)
val surfaceContainerLowLight = Color(0xFFFFFFFF)
val surfaceVariantLight = Color(0xFFE6E4DD)
val onSurfaceLight = Color(0xFF17191C)
val onSurfaceVariantLight = Color(0xFF626770)
val outlineLight = Color(0xFFD0CEC6)
val outlineVariantLight = Color(0xFFE3E1DA)
val errorLight = Color(0xFFC94A4B)
val onErrorLight = Color(0xFFFFFFFF)
val errorContainerLight = Color(0xFFFCE2E2)
val onErrorContainerLight = Color(0xFF6B1516)

// Warm Obsidian Mineral dark palette (zero cold blue cast; seamless with all 6 chart hues)
val primaryDark = Color(0xFFECEEF0)
val onPrimaryDark = Color(0xFF111214)
val primaryContainerDark = Color(0xFF282B30)
val onPrimaryContainerDark = Color(0xFFECEEF0)
val secondaryDark = Color(0xFF9CA0A8)
val secondaryContainerDark = Color(0xFF282B30)
val onSecondaryContainerDark = Color(0xFFECEEF0)
val backgroundDark = Color(0xFF111214)
val surfaceDark = Color(0xFF1A1C1F)
val surfaceContainerLowDark = Color(0xFF1A1C1F)
val surfaceVariantDark = Color(0xFF24272C)
val onSurfaceDark = Color(0xFFF3F4F6)
val onSurfaceVariantDark = Color(0xFF9CA0A8)
val outlineDark = Color(0xFF3A3E46)
val outlineVariantDark = Color(0xFF2A2D33)
val errorDark = Color(0xFFE86869)
val onErrorDark = Color(0xFF1F0809)
val errorContainerDark = Color(0xFF2B1719)
val onErrorContainerDark = Color(0xFFF9D6D7)

data class BandVisualColors(
  val bg: Color,
  val border: Color,
  val ink: Color,
  val subInk: Color,
  val accent: Color,
  val badgeInk: Color,
  val btnBg: Color,
  val btnFg: Color,
  val btnBorder: Color,
)

/**
 * Shared light and dark tonal surfaces for the 6 locked US EPA PM2.5 / AQI chart colors.
 */
object BandSurfacePalette {

  fun resolve(
    band: AqiBandMeta?,
    isOn: Boolean = true,
    darkTheme: Boolean,
  ): BandVisualColors {
    if (!isOn) {
      return if (darkTheme) {
        BandVisualColors(
          bg = Color(0xFF1A1C1F),
          border = Color(0xFF2E3239),
          ink = Color(0xFFE5E7EB),
          subInk = Color(0xFF9CA0A8),
          accent = Color(0xFF4E535B),
          badgeInk = Color(0xFFF3F4F6),
          btnBg = Color(0xFFECEEF0),
          btnFg = Color(0xFF111214),
          btnBorder = Color(0xFFECEEF0),
        )
      } else {
        BandVisualColors(
          bg = Color(0xFFECEAE4),
          border = Color(0xFFD5D2CA),
          ink = Color(0xFF1C1E22),
          subInk = Color(0xFF626770),
          accent = Color(0xFF6E737B),
          badgeInk = Color(0xFFFFFFFF),
          btnBg = Color(0xFF1C1E22),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF1C1E22),
        )
      }
    }

    val bandId = band?.id ?: AqiBandId.GOOD
    val accent = Color(band?.accentColorHex ?: 0xFFA5C965)
    val badgeInk = Color(0xFF111214)

    return if (darkTheme) {
      when (bandId) {
        AqiBandId.GOOD -> BandVisualColors(
          bg = Color(0xFF1B2117),
          border = Color(0xFF495E2C),
          ink = Color(0xFFF3F6EE),
          subInk = Color(0xFFB8CF8F),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF2A361E),
          btnFg = Color(0xFFE7F0D6),
          btnBorder = Color(0xFF566F33),
        )
        AqiBandId.MODERATE -> BandVisualColors(
          bg = Color(0xFF232016),
          border = Color(0xFF635424),
          ink = Color(0xFFF7F4EA),
          subInk = Color(0xFFDEC67E),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF38321D),
          btnFg = Color(0xFFF5E9C2),
          btnBorder = Color(0xFF78652B),
        )
        AqiBandId.SENSITIVE_GROUPS -> BandVisualColors(
          bg = Color(0xFF251C16),
          border = Color(0xFF6B3F22),
          ink = Color(0xFFF8F0EB),
          subInk = Color(0xFFE8A87E),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF3C291D),
          btnFg = Color(0xFFF9DECC),
          btnBorder = Color(0xFF824C29),
        )
        AqiBandId.UNHEALTHY -> BandVisualColors(
          bg = Color(0xFF241719),
          border = Color(0xFF682C2E),
          ink = Color(0xFFF9EEEE),
          subInk = Color(0xFFE69697),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF3A1F22),
          btnFg = Color(0xFFF9D6D7),
          btnBorder = Color(0xFF7D3538),
        )
        AqiBandId.VERY_UNHEALTHY -> BandVisualColors(
          bg = Color(0xFF1F1A24),
          border = Color(0xFF4D395D),
          ink = Color(0xFFF3EFF7),
          subInk = Color(0xFFBE9FD1),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF2F2638),
          btnFg = Color(0xFFE7DCF0),
          btnBorder = Color(0xFF5E4672),
        )
        AqiBandId.HAZARDOUS -> BandVisualColors(
          bg = Color(0xFF211A1D),
          border = Color(0xFF513A42),
          ink = Color(0xFFF4EEF0),
          subInk = Color(0xFFC1A2AC),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF33252A),
          btnFg = Color(0xFFE8DCE0),
          btnBorder = Color(0xFF634650),
        )
      }
    } else {
      when (bandId) {
        AqiBandId.GOOD -> BandVisualColors(
          bg = Color(0xFFEEF6DC),
          border = Color(0xFFA5C965),
          ink = Color(0xFF2C4309),
          subInk = Color(0xFF486914),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF2C4309),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF2C4309),
        )
        AqiBandId.MODERATE -> BandVisualColors(
          bg = Color(0xFFFDF6D8),
          border = Color(0xFFE5BE42),
          ink = Color(0xFF564104),
          subInk = Color(0xFF755B0A),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF564104),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF564104),
        )
        AqiBandId.SENSITIVE_GROUPS -> BandVisualColors(
          bg = Color(0xFFFDEADD),
          border = Color(0xFFF49457),
          ink = Color(0xFF6B2C05),
          subInk = Color(0xFF8A3C0C),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF6B2C05),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF6B2C05),
        )
        AqiBandId.UNHEALTHY -> BandVisualColors(
          bg = Color(0xFFFCE2E2),
          border = Color(0xFFE86869),
          ink = Color(0xFF6B1516),
          subInk = Color(0xFF8A2425),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF6B1516),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF6B1516),
        )
        AqiBandId.VERY_UNHEALTHY -> BandVisualColors(
          bg = Color(0xFFEFE7F5),
          border = Color(0xFF9C78B5),
          ink = Color(0xFF412257),
          subInk = Color(0xFF5B3477),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF412257),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF412257),
        )
        AqiBandId.HAZARDOUS -> BandVisualColors(
          bg = Color(0xFFEFE7EA),
          border = Color(0xFF987480),
          ink = Color(0xFF452731),
          subInk = Color(0xFF613946),
          accent = accent,
          badgeInk = badgeInk,
          btnBg = Color(0xFF452731),
          btnFg = Color(0xFFFFFFFF),
          btnBorder = Color(0xFF452731),
        )
      }
    }
  }
}
