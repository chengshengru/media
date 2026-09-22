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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * An RGBA8888 image produced by a libass compose pass.
 *
 * <p>This is the readback representation used by tests and diagnostics. Normal playback keeps the
 * pixels on the overlay surface and never allocates an image. The byte order is the one libass
 * emits, i.e. {@code R}, {@code G}, {@code B}, {@code A} with a row stride of {@code width * 4}.
 */
@UnstableApi
public final class LibassImage {

  private final ByteBuffer pixels;
  private final int width;
  private final int height;

  /**
   * @param pixels The RGBA8888 pixel data, whose remaining bytes must be at least {@code width *
   *     height * 4}.
   * @param width The image width in pixels.
   * @param height The image height in pixels.
   */
  public LibassImage(byte[] pixels, int width, int height) {
    this(ByteBuffer.wrap(pixels), width, height);
  }

  /**
   * @param pixels The RGBA8888 pixel data, whose remaining bytes must be at least {@code width *
   *     height * 4}.
   * @param width The image width in pixels.
   * @param height The image height in pixels.
   */
  public LibassImage(ByteBuffer pixels, int width, int height) {
    if (width <= 0 || height <= 0) {
      throw new IllegalArgumentException("image dimensions must be positive");
    }
    if (pixels.remaining() < width * height * 4) {
      throw new IllegalArgumentException("pixel buffer is smaller than the image");
    }
    this.pixels = pixels.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    this.width = width;
    this.height = height;
  }

  /** Returns a read-only view of the RGBA8888 pixel data. */
  public ByteBuffer pixels() {
    return pixels.asReadOnlyBuffer();
  }

  /** Returns the image width in pixels. */
  public int width() {
    return width;
  }

  /** Returns the image height in pixels. */
  public int height() {
    return height;
  }

  /** Returns the row stride in bytes. */
  public int stride() {
    return width * 4;
  }

  /** Returns the size of the pixel data in bytes. */
  public int size() {
    return width * height * 4;
  }

  /** Copies the pixel data into a new array. */
  public byte[] toByteArray() {
    ByteBuffer source = pixels.asReadOnlyBuffer();
    byte[] result = new byte[width * height * 4];
    source.get(result);
    return result;
  }

  @Override
  public String toString() {
    return "LibassImage{" + width + "x" + height + '}';
  }
}
