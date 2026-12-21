package com.pocketjarvis.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pocketjarvis.app.R
import com.pocketjarvis.app.automation.LyraAccessibilityService

fun accessibilityGranted(context: Context? = null): Boolean {
    if (LyraAccessibilityService.instance != null) return true
    if (context == null) return false
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.contains(context.packageName, ignoreCase = true)
}

fun overlayGranted(context: Context): Boolean = Settings.canDrawOverlays(context)

fun micGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

fun allPermissionsGranted(context: Context): Boolean =
    accessibilityGranted(context) && overlayGranted(context) && micGranted(context)

@Composable
fun SetupScreen(refreshKey: Int, onLaunch: () -> Unit) {
    val context = LocalContext.current
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val accessible = remember(refreshKey) { accessibilityGranted(context) }
    val overlay = remember(refreshKey) { overlayGranted(context) }
    val mic = remember(refreshKey) { micGranted(context) }
    val images = remember(refreshKey) { imagesGranted(context) }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LyraBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Welcome to Lyra",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = LyraText
        )
        Spacer(Modifier.height(12.dp))
        LiveOrb(state = LyraState.IDLE, size = 170.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Lyra ko kaam karne ke liye ye permissions chahiye:",
            style = MaterialTheme.typography.bodyMedium,
            color = LyraMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))

        PermissionRow(
            icon = Icons.Filled.TouchApp,
            title = "Accessibility Service",
            subtitle = "Apps chalana aur screen padhna",
            granted = accessible
        ) {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        Spacer(Modifier.height(10.dp))
        PermissionRow(
            icon = Icons.Filled.Layers,
            title = "Display Over Other Apps",
            subtitle = "Floating avatar aur edge glow",
            granted = overlay
        ) {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        Spacer(Modifier.height(10.dp))
        PermissionRow(
            icon = Icons.Filled.Mic,
            title = "Record Audio",
            subtitle = "Voice input ke liye",
            granted = mic
        ) {
            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        Spacer(Modifier.height(10.dp))
        PermissionRow(
            icon = Icons.Filled.Photo,
            title = "Photos",
            subtitle = "Generated images ko save aur share karne ke liye",
            granted = images
        ) {
            imageLauncher.launch(imagesPermission())
        }
        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(listOf(LyraCyan, LyraPurple)))
                .clickable(onClick = onLaunch),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Launch Lyra",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = LyraSurface,
        border = BorderStroke(1.dp, LyraSurfaceVariant)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = LyraCyan, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = LyraText
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LyraMuted
                )
            }
            Switch(checked = granted, onCheckedChange = null)
        }
    }
}

fun imagesPermission(): String =
    if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
    else Manifest.permission.READ_EXTERNAL_STORAGE

fun imagesGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, imagesPermission()) == PackageManager.PERMISSION_GRANTED
