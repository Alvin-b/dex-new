package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

val DexBrandRoyalBlue = Color(0xFF1D58D8)
val DexBrandOrange = Color(0xFFF97316)
val DexBrandAmber = Color(0xFFF59E0B)
val DexBrandIndigoBg = Color(0xFF1A184D)

@Composable
fun DexLogisticsBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    showCardContainer: Boolean = true
) {
    if (showCardContainer) {
        Box(
            modifier = modifier
                .size(size)
                .shadow(16.dp, RoundedCornerShape(22.dp), spotColor = DexBrandRoyalBlue)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF2E2675), Color(0xFF16123E))
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            DexBrandRoyalBlue.copy(alpha = 0.5f),
                            DexBrandOrange.copy(alpha = 0.3f)
                        )
                    ),
                    shape = RoundedCornerShape(22.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.dex_logistics_logo_1789298386051),
                contentDescription = "DEX Logistics Logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        Image(
            painter = painterResource(id = R.drawable.dex_logistics_logo_1789298386051),
            contentDescription = "DEX Logistics Logo",
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun DexLogisticsTextBrand(
    modifier: Modifier = Modifier,
    titleSize: Float = 36f,
    subtitleSize: Float = 18f
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // "DEX" with Royal Blue D, E and X with Orange accent
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "DE",
                fontSize = titleSize.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif,
                color = DexBrandRoyalBlue,
                letterSpacing = 1.sp
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = DexBrandOrange)) {
                        append("X")
                    }
                },
                fontSize = titleSize.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = 1.sp
            )
        }

        // Orange horizontal accent rule line
        Box(
            modifier = Modifier
                .width((titleSize * 2.2f).dp)
                .height(3.dp)
                .background(DexBrandOrange, RoundedCornerShape(2.dp))
        )

        Spacer(Modifier.height(3.dp))

        // "logistics"
        Text(
            text = "logistics",
            fontSize = subtitleSize.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.SansSerif,
            color = DexBrandOrange,
            letterSpacing = 2.sp
        )
    }
}
