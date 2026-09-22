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

import androidx.annotation.Nullable;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.UnstableApi;
import java.io.File;
import java.io.IOException;

/**
 * Public entry point to the packaged {@code libexo_ass.so}.
 *
 * <p>The native renderer ships for {@code arm64-v8a} and {@code armeabi-v7a}. On any other ABI the
 * library is absent from the APK, so {@link #isSupported()} reports {@code false} and every libass
 * consumer falls back to the compatible {@code SubtitleView} path instead of failing.
 */
@UnstableApi
public final class LibassNative {

  private static final String TAG = "LibassNative";
  private static final String LIBRARY_NAME = "exo_ass";

  private static final int STATE_UNKNOWN = 0;
  private static final int STATE_SUPPORTED = 1;
  private static final int STATE_UNSUPPORTED = 2;

  private static volatile int state = STATE_UNKNOWN;

  /** Returns whether this device can run the packaged libass renderer. */
  public static boolean isSupported() {
    int current = state;
    if (current == STATE_UNKNOWN) {
      current = load() ? STATE_SUPPORTED : STATE_UNSUPPORTED;
      state = current;
    }
    return current == STATE_SUPPORTED;
  }

  /** Returns the name of the shared library backing this class. */
  public static String libraryName() {
    return LIBRARY_NAME;
  }

  /** Returns whether the native library is currently mapped into this process. */
  public static boolean isLoaded() {
    return state == STATE_SUPPORTED;
  }

  private static synchronized boolean load() {
    try {
      AssNative.ensureLoaded();
      return true;
    } catch (UnsatisfiedLinkError error) {
      Log.w(TAG, "libexo_ass is not packaged for this ABI", error);
      return false;
    }
  }

  /**
   * Returns the family name of a side-loaded font file, or {@code null} when it cannot be read.
   *
   * <p>Convenience wrapper around {@link LibassFontFile#getFamilyName} for callers that do not want
   * to handle the checked exception.
   */
  @Nullable
  public static String getFontFamilyName(File file) {
    try {
      return LibassFontFile.getFamilyName(file);
    } catch (IOException | RuntimeException error) {
      Log.w(TAG, "font family name unavailable", error);
      return null;
    }
  }

  private LibassNative() {}
}
