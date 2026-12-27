package com.cattailsw.mediaplayer

/** Changing effects on an existing Media3 player cannot add or remove its GL video sink. */
internal enum class VideoRoute { DIRECT, EFFECTS }

internal fun videoRoute(tv: Boolean, picture: Picture, fallback: Boolean): VideoRoute =
    if (fallback || (tv && !picture.filtered)) VideoRoute.DIRECT else VideoRoute.EFFECTS

internal fun canSwitchVideoRoute(seekable: Boolean, live: Boolean, dynamic: Boolean) =
    seekable && !live && !dynamic
