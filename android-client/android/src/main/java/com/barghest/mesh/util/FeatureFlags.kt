// Copyright (c) Tailscale Inc & contributors
// SPDX-License-Identifier: BSD-3-Clause
//
// Modifications licensed under the MIT license (see LICENSE).
package com.barghest.mesh.util

object FeatureFlags {

  // Map to hold the feature flags
  private val flags: MutableMap<String, Boolean> = mutableMapOf()

  fun initialize(defaults: Map<String, Boolean>) {
    flags.clear()
    flags.putAll(defaults)
  }

  fun enable(feature: String) {
    flags[feature] = true
  }

  fun disable(feature: String) {
    flags[feature] = false
  }

  fun isEnabled(feature: String): Boolean {
    return flags[feature] ?: false
  }
}
