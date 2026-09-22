/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.media3.exoplayer.libass;

import androidx.media3.common.C;
import androidx.media3.common.ColorInfo;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;

/** Video eligibility and the color contract for the independent SDR subtitle surface. */
final class AssVideoPolicy {

  /**
   * Returns whether the session may compose ASS over {@code video}.
   *
   * <p>Rotated, DRM protected and otherwise unsupported video keeps the compatible path, because
   * the overlay surface cannot follow a rotated or protected video surface.
   */
  static boolean supports(Format video) {
    ColorInfo color = video.colorInfo;
    return video.width > 0
        && video.height > 0
        && video.rotationDegrees == 0
        && video.drmInitData == null
        && video.cryptoType == C.CRYPTO_TYPE_NONE
        && (color == null
            || color.colorTransfer == Format.NO_VALUE
            || color.colorTransfer == C.COLOR_TRANSFER_SDR
            || color.colorTransfer == C.COLOR_TRANSFER_ST2084
            || color.colorTransfer == C.COLOR_TRANSFER_HLG);
  }

  static boolean usesSdrRgb(Format video) {
    ColorInfo color = video.colorInfo;
    return MimeTypes.VIDEO_DOLBY_VISION.equals(video.sampleMimeType)
        || color != null
            && (ColorInfo.isTransferHdr(color) || color.colorSpace == C.COLOR_SPACE_BT2020);
  }

  static int colorSpace(Format video) {
    if (usesSdrRgb(video)) {
      return AssNative.COLOR_SPACE_SDR_RGB;
    }
    ColorInfo color = video.colorInfo;
    return color == null || color.colorSpace == Format.NO_VALUE
        ? (video.height <= 576 ? C.COLOR_SPACE_BT601 : C.COLOR_SPACE_BT709)
        : color.colorSpace;
  }

  static int colorRange(Format video) {
    if (usesSdrRgb(video)) {
      return C.COLOR_RANGE_FULL;
    }
    ColorInfo color = video.colorInfo;
    return color == null || color.colorRange == Format.NO_VALUE
        ? C.COLOR_RANGE_LIMITED
        : color.colorRange;
  }

  private AssVideoPolicy() {}
}
