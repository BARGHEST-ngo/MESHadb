package com.barghest.mesh.ui.view.mesh

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barghest.mesh.CaptureSession
import com.barghest.mesh.R
import com.barghest.mesh.ui.theme.MeshRadii
import com.barghest.mesh.ui.theme.meshBg
import com.barghest.mesh.ui.theme.meshCard
import com.barghest.mesh.ui.theme.meshMuted
import com.barghest.mesh.ui.theme.meshText2
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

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