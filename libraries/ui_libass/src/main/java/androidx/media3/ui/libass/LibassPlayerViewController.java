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
package androidx.media3.ui.libass;

import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.Nullable;
import androidx.media3.common.Player;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.Assertions;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.libass.LibassPlaybackSession;
import androidx.media3.exoplayer.libass.LibassSubtitleController;
import androidx.media3.exoplayer.text.SecondaryTextOutput;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import java.util.function.Consumer;

/**
 * Binds a libass overlay and the secondary subtitle view to a {@link PlayerView}.
 *
 * <p>Two subtitle presentations can be visible at the same time:
 *
 * <ul>
 *   <li>the <b>ASS overlay</b>, a translucent surface above the video surface that the native
 *       renderer composes into. It replaces the compatible {@link SubtitleView} for the track the
 *       side-channel observes, which is hidden — not detached — while the overlay is active;
 *   <li>the <b>secondary view</b>, an ordinary {@link SubtitleView} owned by this class and fed from
 *       {@link SecondaryTextOutput}. It is configured through {@link
 *       #setSecondarySubtitleViewConfigurator}, so an application can style it exactly like its
 *       primary subtitle view.
 * </ul>
 *
 * <p>All methods must be called on the main thread.
 */
@UnstableApi
public final class LibassPlayerViewController {

  private final Player player;
  private final LibassPlaybackSession playbackSession;
  private final LibassSubtitleController subtitleController;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());

  @Nullable private PlayerView playerView;
  @Nullable private SubtitleView secondarySubtitleView;
  @Nullable private Consumer<SubtitleView> secondarySubtitleViewConfigurator;
  @Nullable private SecondaryTextOutput.Listener outputListener;
  @Nullable private CaptionStyleCompat styleOverride;
  @Nullable private String fontFamily;
  private boolean closed;

  /**
   * @param player The player being presented.
   * @param playbackSession The libass session that owns the overlay.
   * @param subtitleController The controller that owns the side-channel handshake.
   */
  public LibassPlayerViewController(
      Player player,
      LibassPlaybackSession playbackSession,
      LibassSubtitleController subtitleController) {
    this.player = Assertions.checkNotNull(player);
    this.playbackSession = Assertions.checkNotNull(playbackSession);
    this.subtitleController = Assertions.checkNotNull(subtitleController);
  }

  /**
   * Binds to a {@link PlayerView}.
   *
   * <p>Binding is idempotent: binding the same view again only refreshes the layout. Binding a
   * different view moves both the overlay and the secondary view.
   */
  public void bind(PlayerView view) {
    checkMain();
    if (closed) {
      throw new IllegalStateException("bind() after close()");
    }
    Assertions.checkNotNull(view);
    if (playerView != null && playerView != view) {
      releaseSecondarySubtitleView();
      playbackSession.detach();
    }
    playerView = view;
    playbackSession.setContext(view.getContext());
    playbackSession.attach(view);
    ensureSecondarySubtitleView(view);
  }

  /**
   * Sets the subtitle style used by the views this controller owns.
   *
   * @param styleOverride The style to force, or {@code null} to keep the default style.
   * @param fontFamily The font family used by the secondary {@link SubtitleView}, or {@code null}
   *     to keep the default family. The ASS overlay is deliberately not affected: the native
   *     renderer resolves the families the script requests through fontconfig, so forcing a
   *     different family onto it would desynchronise the overlay from the script's styling.
   */
  public void setStyleOverride(
      @Nullable CaptionStyleCompat styleOverride, @Nullable String fontFamily) {
    checkMain();
    this.styleOverride = styleOverride;
    this.fontFamily = fontFamily;
    applyStyle();
  }

  /** Returns the player this controller presents. */
  public Player getPlayer() {
    return player;
  }

  /**
   * Sets the callback that configures the secondary subtitle view.
   *
   * <p>The callback is invoked immediately when a secondary view already exists, and again whenever
   * the view is recreated by {@link #bind}. It receives the view, not a copy, and may apply any
   * {@link SubtitleView} configuration it needs.
   *
   * @param configurator The callback, or {@code null} to stop configuring the view.
   */
  public void setSecondarySubtitleViewConfigurator(@Nullable Consumer<SubtitleView> configurator) {
    checkMain();
    this.secondarySubtitleViewConfigurator = configurator;
    if (configurator != null && secondarySubtitleView != null) {
      configurator.accept(secondarySubtitleView);
    }
  }

  /**
   * Releases the views and detaches the overlay.
   *
   * <p>Call before {@link LibassPlaybackSession#close()}.
   */
  public void close() {
    checkMain();
    if (closed) {
      return;
    }
    closed = true;
    releaseSecondarySubtitleView();
    playbackSession.detach();
    playerView = null;
  }

  private void ensureSecondarySubtitleView(PlayerView view) {
    if (secondarySubtitleView == null) {
      secondarySubtitleView = new SubtitleView(view.getContext());
      secondarySubtitleView.setLayoutParams(
          new FrameLayout.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
      secondarySubtitleView.setClickable(false);
      secondarySubtitleView.setFocusable(false);
      view.addView(secondarySubtitleView);
      // The secondary track is not the primary CueGroup the player reports, so it is taken from the
      // output of the renderer that carries it.
      SecondaryTextOutput output = subtitleController.getSecondaryTextOutput();
      if (output != null && outputListener == null) {
        outputListener = this::onSecondaryCues;
        output.setListener(outputListener);
      }
    }
    applyStyle();
    Consumer<SubtitleView> configurator = secondarySubtitleViewConfigurator;
    if (configurator != null) {
      configurator.accept(secondarySubtitleView);
    }
  }

  private void onSecondaryCues(CueGroup cueGroup) {
    // Called on the playback thread. SubtitleView is main-thread only.
    mainHandler.post(
        () -> {
          SubtitleView view = secondarySubtitleView;
          if (view != null && !closed) {
            view.setCues(cueGroup.cues);
          }
        });
  }

  private void applyStyle() {
    SubtitleView secondary = secondarySubtitleView;
    if (secondary == null) {
      return;
    }
    secondary.setStyle(buildStyle());
  }

  private CaptionStyleCompat buildStyle() {
    CaptionStyleCompat base =
        styleOverride == null ? CaptionStyleCompat.DEFAULT : styleOverride;
    if (fontFamily == null) {
      return base;
    }
    // A per-view typeface is the only font channel SubtitleView exposes, so only the typeface is
    // replaced; every other attribute of the base style is carried over unchanged.
    return new CaptionStyleCompat(
        base.foregroundColor,
        base.backgroundColor,
        base.windowColor,
        base.edgeType,
        base.edgeColor,
        Typeface.create(fontFamily, Typeface.NORMAL),
        base.edgeWidth,
        base.shadowOffset);
  }

  private void releaseSecondarySubtitleView() {
    SecondaryTextOutput output = subtitleController.getSecondaryTextOutput();
    if (output != null && outputListener != null) {
      output.setListener(null);
    }
    outputListener = null;
    if (secondarySubtitleView != null) {
      ViewGroup parent = (ViewGroup) secondarySubtitleView.getParent();
      if (parent != null) {
        parent.removeView(secondarySubtitleView);
      }
      secondarySubtitleView.setCues(null);
      secondarySubtitleView = null;
    }
  }

  private void checkMain() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("libass view controller requires the main thread");
    }
  }
}
