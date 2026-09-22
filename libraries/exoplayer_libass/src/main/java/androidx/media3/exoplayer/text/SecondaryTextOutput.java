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
package androidx.media3.exoplayer.text;

import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Output of the libass owned text renderer, and the handshake that installs the side-channel.
 *
 * <p>A {@link TextRenderer} that is constructed with this instance as its {@link TextOutput} also
 * treats it as its {@link TextRenderer.Observer} (see {@code TextRenderer}'s constructor), so
 * publishing one instance is enough to wire the ASS side-channel for that renderer. An application
 * therefore only has to do:
 *
 * <pre>{@code
 * SecondaryTextOutput output = new SecondaryTextOutput();
 * // ... add new TextRenderer(output, outputLooper) as a renderer ...
 * new LibassSubtitleController(player, session, trackSelectorFactory, output);
 * }</pre>
 *
 * <p>Both roles are kept in separate namespaces on purpose: {@link #onCues(CueGroup)} is the {@link
 * TextOutput} path (the compatible cues, which remain authoritative and are never replaced) while
 * {@link #onCues(TextRenderer.Stream, long, CueGroup)} is the observer path.
 *
 * <p>Every callback runs on the playback thread. The class therefore only publishes values and
 * never calls a consumer inline; consumers poll {@link #getLatestCueGroup()} from their own thread.
 */
@UnstableApi
public final class SecondaryTextOutput implements TextOutput, TextRenderer.Observer {

  /** Receives the compatible cues published by the owning {@link TextRenderer}. */
  public interface Listener {

    /** Called on the playback thread whenever the compatible cues change. */
    void onCues(CueGroup cueGroup);
  }

  private final AtomicReference<CueGroup> latestCueGroup = new AtomicReference<>();
  private final AtomicReference<TextRenderer.Observer> delegate = new AtomicReference<>();
  private final AtomicReference<Listener> listener = new AtomicReference<>();

  public SecondaryTextOutput() {}

  /**
   * Sets the observer that receives the side-channel callbacks.
   *
   * <p>Passing {@code null} detaches the side-channel without touching cue output, which is how a
   * setting change avoids recreating the player.
   */
  public void setDelegate(@Nullable TextRenderer.Observer delegate) {
    this.delegate.set(delegate);
  }

  /** Sets the listener that receives the compatible cues, replacing any previous listener. */
  public void setListener(@Nullable Listener listener) {
    this.listener.set(listener);
  }

  /** Returns the most recent compatible {@link CueGroup}, or {@code null} if none was published. */
  @Nullable
  public CueGroup getLatestCueGroup() {
    return latestCueGroup.get();
  }

  /** Returns whether a side-channel consumer is currently attached. */
  public boolean isAttached() {
    return delegate.get() != null;
  }

  @Override
  public void onCues(CueGroup cueGroup) {
    latestCueGroup.set(cueGroup);
    Listener current = listener.get();
    if (current != null) {
      current.onCues(cueGroup);
    }
  }

  @Override
  public void onStream(TextRenderer.Stream stream, long generation) {
    TextRenderer.Observer current = delegate.get();
    if (current != null) {
      current.onStream(stream, generation);
    }
  }

  @Override
  public void onReset(TextRenderer.Stream stream, long generation, long positionUs) {
    TextRenderer.Observer current = delegate.get();
    if (current != null) {
      current.onReset(stream, generation, positionUs);
    }
  }

  @Override
  public void onSample(
      TextRenderer.Stream stream, long generation, Format format, ByteBuffer data, long timeUs) {
    TextRenderer.Observer current = delegate.get();
    if (current != null) {
      current.onSample(stream, generation, format, data, timeUs);
    }
  }

  @Override
  public void onClock(
      TextRenderer.Stream readingStream,
      @Nullable TextRenderer.Stream displayingStream,
      long generation,
      long positionUs,
      long textOffsetUs,
      boolean started,
      boolean ended) {
    TextRenderer.Observer current = delegate.get();
    if (current != null) {
      current.onClock(
          readingStream, displayingStream, generation, positionUs, textOffsetUs, started, ended);
    }
  }

  @Override
  public void onCues(
      @Nullable TextRenderer.Stream displayingStream, long generation, CueGroup cues) {
    // The compatible output stays authoritative; the observer cue callback is intentionally unused
    // so that the two cue paths can never both drive the same view.
  }

  @Override
  public void onDisabled(long generation) {
    TextRenderer.Observer current = delegate.get();
    if (current != null) {
      current.onDisabled(generation);
    }
  }
}
