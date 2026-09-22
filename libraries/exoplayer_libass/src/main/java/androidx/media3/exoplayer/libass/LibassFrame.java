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

import androidx.media3.common.util.UnstableApi;

/**
 * Result of one libass compose pass.
 *
 * <p>The frame is a description of the most recent render, not a pixel buffer: the rendered pixels
 * already live in the overlay surface owned by the native renderer. {@link #timeMs} is the script
 * time that was fed to libass, which is the value a caller should compare against the renderer clock
 * when deciding whether a further pass is needed.
 */
@UnstableApi
public final class LibassFrame {

  /** Sentinel returned instead of a time when no compose pass has completed yet. */
  public static final long TIME_UNSET = Long.MIN_VALUE;

  private final long timeMs;
  private final int width;
  private final int height;
  private final boolean changed;

  /**
   * @param timeMs The script time of the pass, or {@link #TIME_UNSET} when nothing was composed.
   * @param width The width of the compose surface in pixels.
   * @param height The height of the compose surface in pixels.
   * @param changed Whether the pass produced content that differs from the previous pass.
   */
  public LibassFrame(long timeMs, int width, int height, boolean changed) {
    this.timeMs = timeMs;
    this.width = width;
    this.height = height;
    this.changed = changed;
  }

  /** Returns the script time of the pass, or {@link #TIME_UNSET}. */
  public long timeMs() {
    return timeMs;
  }

  /** Returns the width of the compose surface in pixels. */
  public int width() {
    return width;
  }

  /** Returns the height of the compose surface in pixels. */
  public int height() {
    return height;
  }

  /** Returns whether the pass produced new content. */
  public boolean changed() {
    return changed;
  }

  @Override
  public String toString() {
    return "LibassFrame{timeMs=" + timeMs + ", " + width + "x" + height + ", changed=" + changed
        + '}';
  }
}
