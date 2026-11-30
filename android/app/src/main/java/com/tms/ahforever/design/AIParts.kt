package com.tms.ahforever.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowCircleUp
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tms.ahforever.app.CloudPermission
import com.tms.ahforever.data.AISource
import com.tms.ahforever.data.AIUnavailable
import com.tms.ahforever.data.CloudNotAllowed
import com.tms.ahforever.data.MarketAIError

/** A small tag saying where an answer was worked out: on the phone, or in the cloud. */
@Composable
fun AISourceTag(source: AISource?) {
    if (source == null) return
    Row(Modifier.clearAndSetSemantics { contentDescription = "Answered ${source.label.lowercase()}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(if (source == AISource.Device) Icons.Rounded.Smartphone else Icons.Rounded.Cloud, null, tint = Theme.muted,
            modifier = Modifier.size(14.dp))
        Text(source.label, style = Type.caption(FontWeight.SemiBold))
    }
}

/** A spinner and a line of text while a model is answering. */
@Composable
fun AIThinking(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        CircularProgressIndicator(Modifier.size(18.dp), color = Theme.gold, strokeWidth = 2.dp)
        Text(text, style = Type.subheadline(color = Theme.muted))
    }
}

/** What to say when a model call fails, in the user's terms. */
object AIFailure {
    fun message(error: Throwable): String = when (error) {
        is MarketAIError, is AIUnavailable, is CloudNotAllowed -> error.message ?: fallback
        else -> fallback
    }

    private const val fallback = "The assistant couldn't answer just now. Try again in a moment."
}

/** What the app says about cloud answers, in one place so the question and Settings can't drift apart. */
object CloudNotice {
    const val PRIVACY_POLICY = "https://forever-ah-scout.web.app/privacy.html"
    const val RECIPIENT = "Google's Gemini, through Google's Firebase service, to write the answer."
    const val SENT = "What you type, the part of the market you pick, and the items and public auction prices being weighed."
    const val KEPT = "Your watch list and price alerts. They stay on this phone."

    /** The note under the switch in Settings. */
    fun settings(isOn: Boolean, hasDeviceModel: Boolean): String {
        val what = "When this phone can't answer by itself, the assistant asks Google's Gemini, through Firebase. That sends what you type, the part of the market you pick, and the items and public auction prices being weighed. Your watch list and price alerts are never sent."
        return when {
            isOn -> what
            hasDeviceModel -> "$what While this is off, the assistant only uses this phone's own model."
            else -> "$what This phone has no model of its own, so the assistant can't answer while this is off."
        }
    }
}

/** Asked once, before the first request that would leave the phone: what is sent, who gets it, and two answers. */
@Composable
fun CloudPermissionSheet(permission: CloudPermission) {
    val links = LocalUriHandler.current
    // It takes one of the two buttons to put the sheet away, so the answer is always one the person gave.
    // It opens at its full height, so both buttons are on screen without scrolling.
    SheetScaffold("Ask the Cloud?", onDismiss = {}, canDismiss = false) {
        GlassPanel {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This answer would come from the cloud. To get it, the app has to send your request off this phone.", style = Type.body())
                CloudFact("Who gets it", CloudNotice.RECIPIENT, Icons.Rounded.Cloud)
                CloudFact("What's sent", CloudNotice.SENT, Icons.Rounded.ArrowCircleUp)
                CloudFact("What isn't", CloudNotice.KEPT, Icons.Rounded.Lock)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("You can change this in Settings.", style = Type.footnote(color = Theme.muted))
                    Text("Privacy Policy", style = Type.footnote(FontWeight.SemiBold, Theme.gold),
                        modifier = Modifier.tap { runCatching { links.openUri(CloudNotice.PRIVACY_POLICY) } })
                }
            }
        }
        BurgundyButton("Allow Cloud Answers") { permission.answer(true) }
        GlassButton("Not Now") { permission.answer(false) }
    }
}

@Composable
private fun CloudFact(title: String, text: String, icon: ImageVector) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = Theme.gold, modifier = Modifier.padding(top = 2.dp).size(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = Type.subheadline(FontWeight.Bold, Theme.gold))
            Text(text, style = Type.subheadline())
        }
    }
}

/** The switch in Settings that changes the answer later, with the same account of what is sent. */
@Composable
fun CloudAnswersPanel(permission: CloudPermission, hasDeviceModel: Boolean) {
    val links = LocalUriHandler.current
    val haptics = rememberHaptics()
    val isOn = permission.isAllowed == true
    GlassPanel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading("Assistant")
            Row(
                Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch) {
                    haptics(Feel.Selection)
                    permission.answer(it)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Cloud answers", style = Type.body(FontWeight.SemiBold), modifier = Modifier.weight(1f))
                Switch(isOn, onCheckedChange = null, colors = SwitchDefaults.colors(
                    checkedThumbColor = Theme.ink, checkedTrackColor = Theme.gold,
                    uncheckedThumbColor = Theme.muted, uncheckedTrackColor = Color.Black.copy(alpha = 0.35f), uncheckedBorderColor = Theme.muted))
            }
            Text(CloudNotice.settings(isOn, hasDeviceModel), style = Type.footnote(color = Theme.muted))
            Text("Privacy Policy", style = Type.footnote(FontWeight.SemiBold, Theme.gold),
                modifier = Modifier.tap { runCatching { links.openUri(CloudNotice.PRIVACY_POLICY) } })
        }
    }
}
