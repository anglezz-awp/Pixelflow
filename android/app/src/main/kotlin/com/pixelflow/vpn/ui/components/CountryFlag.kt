package com.pixelflow.vpn.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun extractCountryCode(text: String): String? {
    var i = 0
    while (i < text.length) {
        val cp1 = text.codePointAt(i)
        val c1Len = Character.charCount(cp1)
        if (i + c1Len < text.length) {
            val cp2 = text.codePointAt(i + c1Len)
            if (cp1 in 0x1F1E6..0x1F1FF && cp2 in 0x1F1E6..0x1F1FF) {
                val l1 = ('A'.code + (cp1 - 0x1F1E6)).toChar()
                val l2 = ('A'.code + (cp2 - 0x1F1E6)).toChar()
                return "$l1$l2"
            }
        }
        i += c1Len
    }
    return null
}

fun stripFlagEmoji(text: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < text.length) {
        val cp1 = text.codePointAt(i)
        val c1Len = Character.charCount(cp1)
        if (i + c1Len < text.length) {
            val cp2 = text.codePointAt(i + c1Len)
            if (cp1 in 0x1F1E6..0x1F1FF && cp2 in 0x1F1E6..0x1F1FF) {
                i += c1Len + Character.charCount(cp2)
                continue
            }
        }
        sb.appendCodePoint(cp1)
        i += c1Len
    }
    return sb.toString().trim()
}

private val SUPPORTED_VECTOR_FLAGS = setOf(
    "RU", "DE", "NL", "FR", "IT", "EE", "LT", "LV", "AT", "PL",
    "UA", "FI", "SE", "CH", "JP", "TR", "US", "GB", "SG", "KZ",
    "AE", "CA", "ES"
)

@Composable
fun CountryFlag(
    code: String?,
    modifier: Modifier = Modifier,
    width: Dp = 24.dp,
) {
    val norm = code?.trim()?.uppercase()
    val height = width * 0.75f
    if (norm.isNullOrEmpty()) {
        Icon(
            imageVector = Icons.Rounded.Public,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.size(width),
        )
        return
    }

    val shape = RoundedCornerShape(4.dp)
    if (norm !in SUPPORTED_VECTOR_FLAGS) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(width, height)
                .clip(shape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .border(0.5.dp, Color.Gray.copy(alpha = 0.25f), shape),
        ) {
            Text(
                text = norm,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        return
    }

    Canvas(
        modifier = modifier
            .size(width, height)
            .clip(shape)
            .border(0.5.dp, Color.Gray.copy(alpha = 0.25f), shape),
    ) {
        val w = size.width
        val h = size.height
        fun hBand(topFrac: Float, heightFrac: Float, color: Color) {
            drawRect(color = color, topLeft = Offset(0f, h * topFrac), size = Size(w, h * heightFrac))
        }
        fun vBand(leftFrac: Float, widthFrac: Float, color: Color) {
            drawRect(color = color, topLeft = Offset(w * leftFrac, 0f), size = Size(w * widthFrac, h))
        }

        when (norm) {
            "RU" -> {
                hBand(0f, 1f / 3f, Color.White)
                hBand(1f / 3f, 1f / 3f, Color(0xFF0039A6))
                hBand(2f / 3f, 1f / 3f, Color(0xFFD52B1E))
            }
            "DE" -> {
                hBand(0f, 1f / 3f, Color(0xFF111111))
                hBand(1f / 3f, 1f / 3f, Color(0xFFDD0000))
                hBand(2f / 3f, 1f / 3f, Color(0xFFFFCE00))
            }
            "NL" -> {
                hBand(0f, 1f / 3f, Color(0xFFAE1C28))
                hBand(1f / 3f, 1f / 3f, Color.White)
                hBand(2f / 3f, 1f / 3f, Color(0xFF21468B))
            }
            "FR" -> {
                vBand(0f, 1f / 3f, Color(0xFF002395))
                vBand(1f / 3f, 1f / 3f, Color.White)
                vBand(2f / 3f, 1f / 3f, Color(0xFFED2939))
            }
            "IT" -> {
                vBand(0f, 1f / 3f, Color(0xFF009246))
                vBand(1f / 3f, 1f / 3f, Color.White)
                vBand(2f / 3f, 1f / 3f, Color(0xFFCE2B37))
            }
            "EE" -> {
                hBand(0f, 1f / 3f, Color(0xFF0072CE))
                hBand(1f / 3f, 1f / 3f, Color(0xFF111111))
                hBand(2f / 3f, 1f / 3f, Color.White)
            }
            "LT" -> {
                hBand(0f, 1f / 3f, Color(0xFFFDB913))
                hBand(1f / 3f, 1f / 3f, Color(0xFF006A44))
                hBand(2f / 3f, 1f / 3f, Color(0xFFC1272D))
            }
            "LV" -> {
                hBand(0f, 1f, Color(0xFF9E3039))
                hBand(0.4f, 0.2f, Color.White)
            }
            "AT" -> {
                hBand(0f, 1f / 3f, Color(0xFFED2939))
                hBand(1f / 3f, 1f / 3f, Color.White)
                hBand(2f / 3f, 1f / 3f, Color(0xFFED2939))
            }
            "PL" -> {
                hBand(0f, 0.5f, Color.White)
                hBand(0.5f, 0.5f, Color(0xFFDC143C))
            }
            "UA" -> {
                hBand(0f, 0.5f, Color(0xFF0057B7))
                hBand(0.5f, 0.5f, Color(0xFFFFD700))
            }
            "FI" -> {
                hBand(0f, 1f, Color.White)
                vBand(7f / 24f, 4f / 24f, Color(0xFF003580))
                hBand(7f / 18f, 4f / 18f, Color(0xFF003580))
            }
            "SE" -> {
                hBand(0f, 1f, Color(0xFF006AA7))
                vBand(7f / 24f, 4f / 24f, Color(0xFFFECC00))
                hBand(7f / 18f, 4f / 18f, Color(0xFFFECC00))
            }
            "CH" -> {
                hBand(0f, 1f, Color(0xFFD52B1E))
                drawRect(Color.White, Offset(w * 10f / 24f, h * 4f / 18f), Size(w * 4f / 24f, h * 10f / 18f))
                drawRect(Color.White, Offset(w * 7f / 24f, h * 7f / 18f), Size(w * 10f / 24f, h * 4f / 18f))
            }
            "JP" -> {
                hBand(0f, 1f, Color.White)
                drawCircle(Color(0xFFBC002D), radius = h * 0.25f, center = Offset(w / 2f, h / 2f))
            }
            "TR" -> {
                hBand(0f, 1f, Color(0xFFE30A17))
                drawCircle(Color.White, radius = h * 0.25f, center = Offset(w * 10f / 24f, h / 2f))
                drawCircle(Color(0xFFE30A17), radius = h * 0.2f, center = Offset(w * 11.5f / 24f, h / 2f))
            }
            "US" -> {
                hBand(0f, 1f, Color(0xFFB22234))
                hBand(2.6f / 18f, 2.2f / 18f, Color.White)
                hBand(7.6f / 18f, 2.2f / 18f, Color.White)
                hBand(12.6f / 18f, 2.2f / 18f, Color.White)
                drawRect(Color(0xFF3C3B6E), Offset.Zero, Size(w * 11f / 24f, h * 9.8f / 18f))
            }
            "GB" -> {
                hBand(0f, 1f, Color(0xFF012169))
                drawLine(Color.White, Offset.Zero, Offset(w, h), strokeWidth = w * 0.12f)
                drawLine(Color.White, Offset(w, 0f), Offset(0f, h), strokeWidth = w * 0.12f)
                drawLine(Color(0xFFC8102E), Offset.Zero, Offset(w, h), strokeWidth = w * 0.06f)
                drawLine(Color(0xFFC8102E), Offset(w, 0f), Offset(0f, h), strokeWidth = w * 0.06f)
                vBand(10f / 24f, 4f / 24f, Color.White)
                hBand(7f / 18f, 4f / 18f, Color.White)
                vBand(10.8f / 24f, 2.4f / 24f, Color(0xFFC8102E))
                hBand(7.8f / 18f, 2.4f / 18f, Color(0xFFC8102E))
            }
            "SG" -> {
                hBand(0f, 0.5f, Color(0xFFEF3340))
                hBand(0.5f, 0.5f, Color.White)
                drawCircle(Color.White, radius = h * 0.14f, center = Offset(w * 6.5f / 24f, h * 0.25f))
                drawCircle(Color(0xFFEF3340), radius = h * 0.12f, center = Offset(w * 7.4f / 24f, h * 0.25f))
            }
            "KZ" -> {
                hBand(0f, 1f, Color(0xFF00AFCA))
                drawCircle(Color(0xFFFEC50C), radius = h * 0.21f, center = Offset(w / 2f, h / 2f))
            }
            "AE" -> {
                hBand(0f, 1f / 3f, Color(0xFF00732F))
                hBand(1f / 3f, 1f / 3f, Color.White)
                hBand(2f / 3f, 1f / 3f, Color(0xFF111111))
                vBand(0f, 6.5f / 24f, Color(0xFFFF0000))
            }
            "CA" -> {
                vBand(0f, 0.25f, Color.Red)
                vBand(0.25f, 0.5f, Color.White)
                vBand(0.75f, 0.25f, Color.Red)
                drawCircle(Color.Red, radius = h * 0.17f, center = Offset(w / 2f, h / 2f))
            }
            "ES" -> {
                hBand(0f, 0.25f, Color(0xFFAA151B))
                hBand(0.25f, 0.5f, Color(0xFFF1BF00))
                hBand(0.75f, 0.25f, Color(0xFFAA151B))
            }
        }
    }
}
