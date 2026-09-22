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

import android.view.Surface;

/**
 * JNI bridge to {@code libexo_ass.so}.
 *
 * <p><b>The binary name of this class is part of the native ABI.</b> JNI resolves a native method
 * through {@code Java_<binary name>_<method name>}, so renaming or relocating this class requires
 * rebuilding the shared library. The module's {@code proguard-rules.txt} keeps it accordingly.
 *
 * <p>All methods are called from the single ASS worker thread owned by {@link AssSession}, never
 * from the playback thread and never from the UI thread. The library is loaded lazily so that an
 * application that never enables libass never maps it.
 */
final class AssNative {

  // HDR/wide-gamut video keeps ASS colors in the independent SDR RGB layer.
  // Zero is outside Media3's BT.601/BT.709 values; exo_ass.cpp must match it.
  static final int COLOR_SPACE_SDR_RGB = 0;

  private static boolean loaded;

  static synchronized void ensureLoaded() {
    if (loaded) {
      return;
    }
    System.loadLibrary("exo_ass");
    loaded = true;
  }

  static native long create(String fontConfig, String[] fontNames, byte[][] fonts);

  static native boolean load(long handle, byte[] utf8);

  static native boolean loadHeader(long handle, byte[] utf8);

  static native boolean chunk(long handle, byte[] utf8, long startMs, long durationMs);

  static native boolean setSurface(long handle, Surface surface);

  static native int render(
      long handle,
      long timeMs,
      int width,
      int height,
      int storageWidth,
      int storageHeight,
      double pixelAspect,
      int colorSpace,
      int colorRange,
      boolean force,
      long[] stats);

  static native void destroy(long handle);

  static native boolean testSurface(long handle, int width, int height);

  static native long createTestFonts(String[] names, byte[][] fonts);

  static native byte[] readPixels(long handle);

  private AssNative() {}
}
