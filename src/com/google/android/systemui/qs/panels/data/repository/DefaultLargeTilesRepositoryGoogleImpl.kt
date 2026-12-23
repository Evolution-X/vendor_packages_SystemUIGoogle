/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.qs.panels.data.repository

import android.content.res.Resources
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.qs.panels.data.repository.DefaultLargeTilesRepository
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.res.R
import javax.inject.Inject

/** Default large tiles, taken from the split internet tile list, and our caffeine tile. */
@SysUISingleton
class DefaultLargeTilesRepositoryGoogleImpl @Inject constructor(@Main resources: Resources) :
    DefaultLargeTilesRepository {
    override val defaultLargeTiles =
        resources
            .getStringArray(R.array.quick_settings_large_tiles_default_split)
            .map(TileSpec::create)
            .toSet() + TileSpec.create("caffeine")
}
