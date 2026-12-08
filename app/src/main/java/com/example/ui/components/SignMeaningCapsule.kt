package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.SignDefinition
import com.example.ui.ActiveSignBanner
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraIndigo
import com.example.ui.theme.GlassBubbleBackdrop
import com.example.ui.theme.GlassCapsuleBorder
import com.example.ui.theme.GlassCapsuleFill
import com.example.ui.theme.GlassMeaningPillFill
import com.example.ui.theme.GlassTextPrimary
import com.example.ui.theme.GlassTextSecondary

/**
 * Layer 1 (Top Center): Floating Sign + Meaning Capsule Popup.
 * Appears smoothly with spring scale + fade only when a sign is actively recognized,
 * and auto-dismisses after the 2.5s inactivity timeout.
 */
@Composable
fun SignMeaningCapsule(
    activeSign: ActiveSignBanner?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = activeSign != null,
        enter = fadeIn(
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
        ) + scaleIn(
            initialScale = 0.86f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ),
        exit = fadeOut(
            animationSpec = spring(stiffness = Spring.StiffnessMedium)
        ) + scaleOut(
            targetScale = 0.90f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium)
        ),
        modifier = modifier
    ) {
        if (activeSign != null) {
            val sign = activeSign.sign
            val capsuleCd = stringResource(R.string.cd_sign_capsule, sign.gloss, sign.meaning)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .shadow(
                        elevation = 14.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.45f),
                        spotColor = AuroraCyan.copy(alpha = 0.22f)
                    )
                    .clip(CircleShape)
                    .background(GlassBubbleBackdrop)
                    .background(GlassCapsuleFill)
                    .border(width = 1.dp, color = GlassCapsuleBorder, shape = CircleShape)
                    .padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                    .testTag("sign_meaning_capsule")
                    .semantics { contentDescription = capsuleCd }
            ) {
                // 1. Canonical Sign Visual Badge
                SignHandshapeBadge(sign = sign)

                // 2. Bold Uppercase Sign Gloss / Label
                Text(
                    text = sign.gloss.uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = GlassTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("sign_capsule_gloss")
                )

                // 3. Nested Meaning Pill (White @ 18% alpha)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GlassMeaningPillFill)
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                        .testTag("sign_capsule_meaning")
                ) {
                    Text(
                        text = sign.meaning,
                        style = MaterialTheme.typography.labelMedium,
                        color = GlassTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SignHandshapeBadge(
    sign: SignDefinition,
    modifier: Modifier = Modifier
) {
    val badgeCd = stringResource(R.string.cd_handshape_badge, sign.gloss)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        AuroraCyan.copy(alpha = 0.30f),
                        AuroraIndigo.copy(alpha = 0.36f)
                    )
                )
            )
            .border(1.dp, GlassCapsuleBorder, CircleShape)
    ) {
        if (sign.isFingerspelling) {
            Text(
                text = sign.gloss.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = GlassTextPrimary
            )
        } else {
            Image(
                painter = painterResource(id = resolveHandshapeDrawable(sign.iconAsset)),
                contentDescription = badgeCd,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@DrawableRes
private fun resolveHandshapeDrawable(assetName: String): Int = when (assetName) {
    "ic_sign_hello" -> R.drawable.ic_sign_hello
    "ic_sign_thank_you" -> R.drawable.ic_sign_thank_you
    "ic_sign_help" -> R.drawable.ic_sign_help
    "ic_sign_water" -> R.drawable.ic_sign_water
    "ic_sign_love" -> R.drawable.ic_sign_love
    "ic_sign_yes" -> R.drawable.ic_sign_yes
    "ic_sign_no" -> R.drawable.ic_sign_no
    "ic_sign_stop" -> R.drawable.ic_sign_stop
    "ic_sign_good" -> R.drawable.ic_sign_good
    "ic_sign_ok" -> R.drawable.ic_sign_ok
    "ic_sign_please" -> R.drawable.ic_sign_please
    else -> R.drawable.ic_sign_default
}
