package org.duofold.live

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable internal fun RootAccessControls() {
    val access by PrivilegedAccess.state().collectAsStateWithLifecycle()
    Text("You can use an existing root manager to authorize Duo.")
    OutlinedButton(enabled = !access.busy, onClick = { PrivilegedAccess.requestRoot(null) }) {
        Text(when {
            access.busy -> "Requesting root…"
            access.root -> "Check root authorization"
            else -> "Use existing root access"
        })
    }
    if (access.root || access.message != "Shizuku selected") Text(access.message)
    if (access.root) {
        TextButton(onClick = PrivilegedAccess::useShizuku) { Text("Use Shizuku instead") }
    }
}

@Composable internal fun ShizukuOnly(content: @Composable () -> Unit) {
    val access by PrivilegedAccess.state().collectAsStateWithLifecycle()
    if (!access.root) content()
}
