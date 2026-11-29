package com.example.peak.data.stream

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Log

data class DeviceCapabilities(
    val supports4kAvc: Boolean = false,
    val supportsHevc: Boolean = false,
    val supportsHevc10Bit: Boolean = false,
    val supports4kHevc: Boolean = false,
    val supportsDolbyVision: Boolean = false,
    val supportsAv1: Boolean = false
) {
    companion object {
        private const val TAG = "DeviceCapabilities"

        val instance: DeviceCapabilities by lazy {
            detectCapabilities()
        }

        private fun detectCapabilities(): DeviceCapabilities {
            var supports4kAvc = false
            var supportsHevc = false
            var supportsHevc10Bit = false
            var supports4kHevc = false
            var supportsDolbyVision = false
            var supportsAv1 = false

            try {
                val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                for (info in codecList.codecInfos) {
                    if (info.isEncoder) continue
                    val types = info.supportedTypes
                    for (type in types) {
                        when {
                            type.equals("video/avc", ignoreCase = true) -> {
                                try {
                                    val caps = info.getCapabilitiesForType(type)
                                    val videoCaps = caps.videoCapabilities
                                    if (videoCaps != null && videoCaps.isSizeSupported(3840, 2160)) {
                                        supports4kAvc = true
                                    }
                                } catch (e: Exception) {
                                    Log.w(TAG, "Error checking AVC caps", e)
                                }
                            }
                            type.equals("video/hevc", ignoreCase = true) -> {
                                supportsHevc = true
                                try {
                                    val caps = info.getCapabilitiesForType(type)
                                    val videoCaps = caps.videoCapabilities
                                    if (videoCaps != null && videoCaps.isSizeSupported(3840, 2160)) {
                                        supports4kHevc = true
                                    }
                                    if (caps.profileLevels != null) {
                                        for (pl in caps.profileLevels) {
                                            val profile = pl.profile
                                            if (profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                                profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                                                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
                                            ) {
                                                supportsHevc10Bit = true
                                                break
                                            }
                                        }
                                    }
                                } catch (e: Exception) {
                                    Log.w(TAG, "Error checking HEVC caps", e)
                                }
                            }
                            type.equals("video/dolby-vision", ignoreCase = true) -> {
                                supportsDolbyVision = true
                            }
                            type.equals("video/av01", ignoreCase = true) -> {
                                supportsAv1 = true
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to query MediaCodecList", e)
            }

            return DeviceCapabilities(
                supports4kAvc = supports4kAvc,
                supportsHevc = supportsHevc,
                supportsHevc10Bit = supportsHevc10Bit,
                supports4kHevc = supports4kHevc,
                supportsDolbyVision = supportsDolbyVision,
                supportsAv1 = supportsAv1
            )
        }
    }
}
