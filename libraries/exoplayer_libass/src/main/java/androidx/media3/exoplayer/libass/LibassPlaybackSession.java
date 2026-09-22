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

import android.content.Context;
import android.os.Looper;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.Assertions;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.text.DefaultSubtitleParserFactory;
import androidx.media3.extractor.text.SubtitleParser;
import androidx.media3.ui.PlayerView;

/**
 * Owns the libass side-channel for one player session.
 *
 * <p>The session is the only object an application has to keep. It supplies the extractor and
 * subtitle parser factories that a {@link androidx.media3.exoplayer.source.MediaSource.Factory}
 * needs, creates the renderer that publishes the renderer clock, and owns the ASS renderer itself.
 *
 * <p>Everything degrades gracefully: when the native renderer is absent (a 32 bit process, or an
 * ABI without the packaged library) {@link #isAvailable()} reports {@code false} and every method
 * becomes a no-op, so the caller keeps the compatible {@code SubtitleView} path.
 */
@UnstableApi
public final class LibassPlaybackSession {

  /**
   * Factories a {@link androidx.media3.exoplayer.source.MediaSource.Factory} needs.
   *
   * <p>They are produced per {@link MediaItem}, because the fonts of one item must never leak into
   * the next.
   */
  public static final class MediaComponents {

    /** Extractor factory that harvests Matroska font attachments for this item. */
    public final ExtractorsFactory extractorsFactory;

    /** Subtitle parser factory paired with {@link #extractorsFactory}. */
    public final SubtitleParser.Factory subtitleParserFactory;

    MediaComponents(
        ExtractorsFactory extractorsFactory, SubtitleParser.Factory subtitleParserFactory) {
      this.extractorsFactory = extractorsFactory;
      this.subtitleParserFactory = subtitleParserFactory;
    }
  }

  private final LibassConfiguration configuration;
  @Nullable private final AssSession assSession;

  @Nullable private MediaItem preloadMediaItem;
  private volatile boolean enabled = true;

  /**
   * @param configuration The renderer configuration.
   * @param enabled Whether libass is enabled. When {@code false} the session is inert and {@link
   *     #isAvailable()} reports {@code false}.
   */
  public LibassPlaybackSession(LibassConfiguration configuration, boolean enabled) {
    this.configuration = Assertions.checkNotNull(configuration);
    this.assSession = AssSession.createIfEnabled(configuration, enabled);
  }

  /** Returns whether the libass renderer can be used. */
  public boolean isAvailable() {
    AssSession current = assSession;
    return current != null && current.isAvailable();
  }

  /** Returns the configuration this session was created with. */
  public LibassConfiguration getConfiguration() {
    return configuration;
  }

  /**
   * Marks the item that the preload manager is about to buffer.
   *
   * <p>Fonts belong to the foreground source. {@link #createMediaComponents} therefore withholds
   * font harvesting for the announced preload item, so that buffering the next episode cannot
   * replace the fonts of the episode that is currently playing. Passing {@code null} (which is what
   * a cleared preload does) restores normal harvesting.
   */
  public void setPreloadMediaItem(@Nullable MediaItem mediaItem) {
    this.preloadMediaItem = mediaItem;
  }

  /**
   * Creates the renderer that keeps the ASS overlay on the renderer clock.
   *
   * <p>The returned renderer supports no formats and never blocks playback. It should be appended
   * to the renderers built by a {@code RenderersFactory} only when {@link #isAvailable()} is {@code
   * true}; a renderer created for an unavailable session is a harmless no-op.
   */
  public Renderer createClockRenderer() {
    return new LibassClockRenderer(assSession);
  }

  /**
   * Creates the factories a {@link androidx.media3.exoplayer.source.MediaSource.Factory} needs for
   * {@code mediaItem}.
   *
   * @param mediaItem The item the factories will be used for.
   * @param defaultExtractorsFactory The extractors factory the caller would use anyway. It is
   *     wrapped, never replaced wholesale, so non-Matroska containers keep their behaviour.
   */
  public MediaComponents createMediaComponents(
      MediaItem mediaItem, ExtractorsFactory defaultExtractorsFactory) {
    AssSession current = assSession;
    AssFontSet fonts = null;
    if (current != null) {
      MediaItem preloading = preloadMediaItem;
      if (preloading == null || !preloading.equals(mediaItem)) {
        fonts = current.beginMediaFonts();
      }
    }
    return new MediaComponents(
        new AssExtractorsFactory(defaultExtractorsFactory, fonts),
        new DefaultSubtitleParserFactory());
  }

  /**
   * Supplies the context used to synthesise a fontconfig file when the configuration has none.
   *
   * <p>Optional. A session whose configuration already carries a fontconfig path never needs it.
   */
  public void setContext(Context context) {
    AssSession current = assSession;
    if (current != null) {
      current.attachContext(context);
    }
  }

  /**
   * Attaches the overlay surface to a {@link androidx.media3.ui.PlayerView}.
   *
   * <p>Must be called on the main thread. The compatible subtitle view is hidden, not detached, so
   * detaching the overlay restores it without a seek or a reload.
   */
  public void attach(PlayerView playerView) {
    AssSession current = assSession;
    if (current != null) {
      current.attach(playerView);
    }
  }

  /** Detaches the overlay surface. Must be called on the main thread. */
  public void detach() {
    AssSession current = assSession;
    if (current != null) {
      current.detach();
    }
  }

  /**
   * Sets the fraction of the video height at which the rendered subtitles are anchored.
   *
   * @param fraction The anchor fraction, clamped to {@code [0, 1]}. {@code 1} preserves the
   *     position chosen by the ASS script.
   */
  public void setBottomPositionFraction(float fraction) {
    AssSession current = assSession;
    if (current != null) {
      current.setBottomPositionFraction(fraction);
    }
  }

  /** Sets the anchor fraction used for the secondary subtitle track. */
  public void setSecondaryBottomPositionFraction(float fraction) {
    AssSession current = assSession;
    if (current != null) {
      current.setSecondaryBottomPositionFraction(fraction);
    }
  }

  /**
   * Sets the font scale of the rendered subtitles.
   *
   * @param scale The scale factor, clamped to {@code [0.5, 3]}.
   * @param apply Whether the scale is currently active. When {@code false} the value is retained but
   *     the overlay is rendered unscaled.
   */
  public void setFontScale(float scale, boolean apply) {
    AssSession current = assSession;
    if (current != null) {
      current.setFontScale(scale, apply);
    }
  }

  /**
   * Enables or disables the overlay without recreating the player.
   *
   * <p>Disabled means the compatible {@code SubtitleView} output is authoritative again, which is
   * how a settings change is applied mid-playback.
   */
  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
    AssSession current = assSession;
    if (current != null) {
      current.setEnabled(enabled);
    }
  }

  /** Returns whether the overlay is currently enabled. */
  public boolean isEnabled() {
    return enabled;
  }

  /**
   * Releases the session.
   *
   * <p>Must be called on the main thread, after the player has been released.
   */
  public void close() {
    AssSession current = assSession;
    if (current == null) {
      return;
    }
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("close() must be called on the main thread");
    }
    current.release();
  }

  /** Returns the internal session, for this library's own consumers. */
  @Nullable
  AssSession getAssSession() {
    return assSession;
  }
}
