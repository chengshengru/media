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
import androidx.media3.common.util.UnstableApi;

/**
 * Configuration for the libass (ASS/SSA) side-channel renderer.
 *
 * <p>Instances are immutable and built through {@link Builder}. Every value has a default, so an
 * application only has to supply the paths it actually controls.
 *
 * <p>The font related values are optional. When {@link #fontConfig()} is {@code null} the native
 * renderer builds its own fontconfig state from the platform font directories, which is only
 * recommended for tests and for callers that cannot write to a cache directory.
 */
@UnstableApi
public final class LibassConfiguration {

  /** Default upper bound of the compose surface, in pixels. */
  public static final int DEFAULT_MAXIMUM_RENDER_PIXELS = 1920 * 1080;

  /** Default upper bound of simultaneously cached glyphs. */
  public static final int DEFAULT_MAXIMUM_GLYPH_COUNT = 4096;

  /** Default upper bound of the native bitmap cache, in megabytes. */
  public static final int DEFAULT_MAXIMUM_BITMAP_CACHE_SIZE_MB = 48;

  /** Builds {@link LibassConfiguration} instances. */
  public static final class Builder {

    @Nullable private String fontConfig;
    @Nullable private String fontsDirectory;
    @Nullable private String defaultFontFamily;
    private int maximumRenderPixels = DEFAULT_MAXIMUM_RENDER_PIXELS;
    private int maximumGlyphCount = DEFAULT_MAXIMUM_GLYPH_COUNT;
    private int maximumBitmapCacheSizeMb = DEFAULT_MAXIMUM_BITMAP_CACHE_SIZE_MB;

    /**
     * Sets the absolute path of the fontconfig file handed to the native renderer.
     *
     * @param fontConfig The path, or {@code null} to let the native layer synthesise one.
     */
    public Builder setFontConfig(@Nullable String fontConfig) {
      this.fontConfig = fontConfig;
      return this;
    }

    /**
     * Sets the directory scanned for additional (side-loaded) font files.
     *
     * @param fontsDirectory The absolute path, or {@code null} to skip side-loaded fonts.
     */
    public Builder setFontsDirectory(@Nullable String fontsDirectory) {
      this.fontsDirectory = fontsDirectory;
      return this;
    }

    /**
     * Sets the font family substituted when a script requests an unavailable family.
     *
     * @param defaultFontFamily The family name, or {@code null} to keep the script's request.
     */
    public Builder setDefaultFontFamily(@Nullable String defaultFontFamily) {
      this.defaultFontFamily = defaultFontFamily;
      return this;
    }

    /**
     * Sets the maximum number of pixels the compose surface may use.
     *
     * <p>Scripts that ask for a larger surface are clamped instead of failing.
     *
     * @param maximumRenderPixels The pixel budget. Must be positive.
     */
    public Builder setMaximumRenderPixels(int maximumRenderPixels) {
      this.maximumRenderPixels = maximumRenderPixels;
      return this;
    }

    /**
     * Sets the maximum number of simultaneously cached glyphs.
     *
     * @param maximumGlyphCount The glyph budget. Must be positive.
     */
    public Builder setMaximumGlyphCount(int maximumGlyphCount) {
      this.maximumGlyphCount = maximumGlyphCount;
      return this;
    }

    /**
     * Sets the maximum size of the native bitmap cache in megabytes.
     *
     * @param maximumBitmapCacheSizeMb The cache budget in megabytes. Must be positive.
     */
    public Builder setMaximumBitmapCacheSizeMb(int maximumBitmapCacheSizeMb) {
      this.maximumBitmapCacheSizeMb = maximumBitmapCacheSizeMb;
      return this;
    }

    /** Returns the immutable configuration. */
    public LibassConfiguration build() {
      if (maximumRenderPixels <= 0) {
        throw new IllegalArgumentException("maximumRenderPixels must be positive");
      }
      if (maximumGlyphCount <= 0) {
        throw new IllegalArgumentException("maximumGlyphCount must be positive");
      }
      if (maximumBitmapCacheSizeMb <= 0) {
        throw new IllegalArgumentException("maximumBitmapCacheSizeMb must be positive");
      }
      return new LibassConfiguration(this);
    }
  }

  @Nullable private final String fontConfig;
  @Nullable private final String fontsDirectory;
  @Nullable private final String defaultFontFamily;
  private final int maximumRenderPixels;
  private final int maximumGlyphCount;
  private final int maximumBitmapCacheSizeMb;

  private LibassConfiguration(Builder builder) {
    this.fontConfig = builder.fontConfig;
    this.fontsDirectory = builder.fontsDirectory;
    this.defaultFontFamily = builder.defaultFontFamily;
    this.maximumRenderPixels = builder.maximumRenderPixels;
    this.maximumGlyphCount = builder.maximumGlyphCount;
    this.maximumBitmapCacheSizeMb = builder.maximumBitmapCacheSizeMb;
  }

  /** Returns the fontconfig path, or {@code null} to let the native layer synthesise one. */
  @Nullable
  public String fontConfig() {
    return fontConfig;
  }

  /** Returns the side-loaded font directory, or {@code null} when unused. */
  @Nullable
  public String fontsDirectory() {
    return fontsDirectory;
  }

  /** Returns the fallback font family, or {@code null} to keep the script's request. */
  @Nullable
  public String defaultFontFamily() {
    return defaultFontFamily;
  }

  /** Returns the maximum number of pixels the compose surface may use. */
  public int maximumRenderPixels() {
    return maximumRenderPixels;
  }

  /** Returns the maximum number of simultaneously cached glyphs. */
  public int maximumGlyphCount() {
    return maximumGlyphCount;
  }

  /** Returns the maximum size of the native bitmap cache, in megabytes. */
  public int maximumBitmapCacheSizeMb() {
    return maximumBitmapCacheSizeMb;
  }
}
