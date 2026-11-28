// Copyright (c) Tailscale Inc & contributors
// SPDX-License-Identifier: BSD-3-Clause
//
// Modifications licensed under the MIT license (see LICENSE).

package com.barghest.mesh.ui.view

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable

@Composable
fun TintedSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
  Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
}
