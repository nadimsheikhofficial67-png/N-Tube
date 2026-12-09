package com.edureminder.quicktube.core.common

/**
 * Windows Media Player does not support AV1 out of the box without a Microsoft Store codec extension.
 * Keep canDecodeAv1 = false so extractors always prefer universal H.264 (avc1) MP4 streams that play everywhere.
 */
actual object DeviceCodecs {
    actual val canDecodeAv1: Boolean = false
}
