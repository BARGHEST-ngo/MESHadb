package com.barghest.mesh.ui.view.mesh

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barghest.mesh.CaptureSession
import com.barghest.mesh.R
import com.barghest.mesh.ui.theme.MeshRadii
import com.barghest.mesh.ui.theme.meshBg
import com.barghest.mesh.ui.theme.meshBgRaised
import com.barghest.mesh.ui.theme.meshBorder
import com.barghest.mesh.ui.theme.meshBorderHi
import com.barghest.mesh.ui.theme.meshCard
import com.barghest.mesh.ui.theme.meshMuted
import com.barghest.mesh.ui.theme.meshText
import com.barghest.mesh.ui.theme.meshText2
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val capturePresets = listOf(
    15L to R.string.mesh_capture_15m,
    30L to R.string.mesh_capture_30m,
    60L to R.string.mesh_capture_1h,
    120L to R.string.mesh_capture_2h,
    0L to R.string.mesh_capture_until_stopped,
)

@Composable
fun MeshCaptureSheet(onCancel: () -> Unit, onStart: (minutes: Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = onCancel))
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(cs.meshBgRaised, shape)
                .border(1.dp, cs.meshBorder, shape)
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp)
                .navigationBarsPadding()               // lift the buttons above the nav bar
            .   verticalScroll(rememberScrollState()), // large fonts: scroll instead of clipping
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(bottom = 18.dp).width(38.dp).height(4.dp).background(cs.meshBorderHi, RoundedCornerShape(2.dp)))
            Text(stringResource(R.string.mesh_capture_sheet_title), color = cs.meshText, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.mesh_capture_sheet_body), color = cs.meshText2, fontSize = 13.5.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            capturePresets.forEach { (minutes, label) ->
                MeshButton(stringResource(label), { onStart(minutes) }, full = true, height = 48.dp, variant = MeshButtonVariant.Secondary)
                Spacer(Modifier.height(8.dp))
            }
            MeshButton(stringResource(R.string.cancel), onCancel, full = true, height = 48.dp, variant = MeshButtonVariant.Ghost)
        }
    }
}

@Composable
fun MeshCapturesScreen(onBack: () -> Unit, capturing: Boolean, onExport: (File) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    // Read again when a capture stops, so the new file shows up.
    val files = remember(capturing) { CaptureSession.saved(context) }
    val timeFmt = remember {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault())
    }

    Column(Modifier.fillMaxSize().background(cs.meshBg)) {
        MeshTopBar(stringResource(R.string.mesh_captures_topbar), onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp)) {
            Text(
                stringResource(R.string.mesh_captures_warning),
                color = cs.meshText2, fontSize = 13.sp, lineHeight = 19.sp,
                modifier = Modifier.padding(bottom = 16.dp),
            )
            if (files.isEmpty()) {
                Text(stringResource(R.string.mesh_captures_empty), color = cs.meshMuted, fontSize = 13.5.sp)
            } else {
                Column(Modifier.fillMaxWidth().background(cs.meshCard, RoundedCornerShape(MeshRadii.card))) {
                    files.forEachIndexed { i, f ->
                        if (i > 0) MeshDivider()
                        MeshRow(
                            icon = "file",
                            title = timeFmt.format(Instant.ofEpochMilli(f.lastModified())),
                            sub = Formatter.formatShortFileSize(context, f.length()),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            trailing = {
                                MeshButton(
                                    stringResource(R.string.mesh_captures_export), { onExport(f) },
                                    variant = MeshButtonVariant.Secondary, height = 36.dp,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}