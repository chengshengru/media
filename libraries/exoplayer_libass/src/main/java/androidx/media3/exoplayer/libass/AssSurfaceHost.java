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

import android.graphics.PixelFormat;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;

/**
 * Main-thread display arbiter. Only the duplicate ASS {@link SubtitleView} is hidden.
 *
 * <p>The host inserts a translucent {@link SurfaceView} directly above the video surface and hands
 * its {@link android.view.Surface} to the session. The compatible {@link SubtitleView} is not
 * detached, only hidden, so falling back costs neither a seek nor a reparse.
 *
 * <p>Layout knobs ({@link AssSession#bottomPositionFraction()}, {@link
 * AssSession#fontScale()}) are applied to the overlay view. They are intentionally coarse: the
 * native renderer composes the script using the surface geometry as the resolved {@code PlayRes}
 * frame, and the host shifts and scales that frame as a whole.
 */
@UnstableApi
final class AssSurfaceHost implements SurfaceHolder.Callback, View.OnLayoutChangeListener {

  private final AssSession session;
  private final PlayerView view;
  private final SubtitleView compatible;

  private SurfaceView video;
  private SurfaceView overlay;
  private boolean hidingCompatible;
  private int compatibleVisibility;

  AssSurfaceHost(AssSession session, PlayerView view) {
    this.session = session;
    this.view = view;
    this.compatible = view.getSubtitleView();
  }

  PlayerView view() {
    return view;
  }

  void update(boolean eligible, boolean active) {
    View current = view.getVideoSurfaceView();
    if (!eligible || !(current instanceof SurfaceView) || !(current.getParent() instanceof FrameLayout)) {
      removeSurface();
      return;
    }
    if (video != current) {
      removeSurface();
      video = (SurfaceView) current;
      FrameLayout parent = (FrameLayout) video.getParent();
      overlay = new SurfaceView(view.getContext());
      overlay.setZOrderMediaOverlay(true);
      overlay.getHolder().setFormat(PixelFormat.TRANSLUCENT);
      overlay.getHolder().addCallback(this);
      overlay.setFocusable(false);
      overlay.setClickable(false);
      overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      overlay.setAlpha(0f);
      FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(video.getLayoutParams());
      if (video.getLayoutParams() instanceof FrameLayout.LayoutParams) {
        params.gravity = ((FrameLayout.LayoutParams) video.getLayoutParams()).gravity;
      }
      parent.addView(overlay, parent.indexOfChild(video) + 1, params);
      video.addOnLayoutChangeListener(this);
    }
    applyLayoutKnobs();
    if (active && overlay != null && overlay.getHolder().getSurface().isValid()) {
      if (!hidingCompatible && compatible != null) {
        compatibleVisibility = compatible.getVisibility();
        hidingCompatible = true;
        compatible.setVisibility(View.INVISIBLE);
      }
      overlay.setAlpha(1f);
    } else {
      showCompatible();
    }
  }

  /**
   * Applies the session's subtitle position and font scale to the overlay view.
   *
   * <p>Called on the main thread only, from {@link #update} and from the layout callback, so that a
   * knob change made while the overlay is already attached is honoured without waiting for the next
   * eligibility change.
   */
  private void applyLayoutKnobs() {
    if (overlay == null) {
      return;
    }
    int height = overlay.getHeight();
    int width = overlay.getWidth();
    if (height <= 0 || width <= 0) {
      return;
    }
    float fraction = session.bottomPositionFraction();
    // A fraction of 1 keeps the composed frame where libass placed it; smaller values raise it.
    overlay.setTranslationY((1f - fraction) * height);
    overlay.setPivotX(width / 2f);
    // Scale around the bottom edge so that the largest line stays anchored.
    overlay.setPivotY(height);
    float scale = session.fontScale();
    overlay.setScaleX(scale);
    overlay.setScaleY(scale);
  }

  private void showCompatible() {
    if (overlay != null) {
      overlay.setAlpha(0f);
    }
    if (hidingCompatible && compatible != null) {
      compatible.setVisibility(compatibleVisibility);
    }
    hidingCompatible = false;
  }

  private void removeSurface() {
    showCompatible();
    if (video != null) {
      video.removeOnLayoutChangeListener(this);
    }
    video = null;
    if (overlay == null) {
      return;
    }
    session.setSurface(this, null, 0, 0, true);
    overlay.getHolder().removeCallback(this);
    if (overlay.getParent() instanceof ViewGroup) {
      ((ViewGroup) overlay.getParent()).removeView(overlay);
    }
    overlay = null;
  }

  void release() {
    removeSurface();
  }

  @Override
  public void surfaceCreated(@NonNull SurfaceHolder holder) {
    if (overlay != null && holder == overlay.getHolder()) {
      session.setSurface(this, holder.getSurface(), overlay.getWidth(), overlay.getHeight(), true);
    }
  }

  @Override
  public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
    if (overlay != null && holder == overlay.getHolder()) {
      session.setSurface(this, holder.getSurface(), width, height, false);
    }
  }

  @Override
  public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
    if (overlay == null || holder != overlay.getHolder()) {
      return;
    }
    showCompatible();
    session.setSurface(this, null, 0, 0, true);
  }

  @Override
  public void onLayoutChange(
      View v,
      int left,
      int top,
      int right,
      int bottom,
      int oldLeft,
      int oldTop,
      int oldRight,
      int oldBottom) {
    if (overlay == null) {
      return;
    }
    applyLayoutKnobs();
    if (overlay.getHolder().getSurface().isValid()) {
      // The overlay follows View layout. The video's fixed buffer dimensions are unrelated.
      session.setSurface(
          this, overlay.getHolder().getSurface(), overlay.getWidth(), overlay.getHeight(), false);
    }
  }
}
