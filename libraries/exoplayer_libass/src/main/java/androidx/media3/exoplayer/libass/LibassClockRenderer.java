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
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.BaseRenderer;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RendererCapabilities;

/**
 * Renderer that publishes the renderer clock to an {@link AssSession}.
 *
 * <p>The session needs the renderer clock to advance the overlay even when the text renderer is
 * idle, for example while a track is selected but no subtitle sample is yet available, or while the
 * compatible path is temporarily unavailable. The renderer owns no {@link
 * androidx.media3.exoplayer.source.SampleStream}: it reports every format as unsupported, so the
 * track selector never selects a track for it and it can never affect which audio, video or text
 * tracks are enabled.
 */
@UnstableApi
final class LibassClockRenderer extends BaseRenderer {

  @Nullable private final AssSession session;

  LibassClockRenderer(@Nullable AssSession session) {
    super(C.TRACK_TYPE_NONE);
    this.session = session;
  }

  @Override
  public String getName() {
    return "LibassClockRenderer";
  }

  @Override
  public @RendererCapabilities.Capabilities int supportsFormat(Format format) {
    return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
  }

  @Override
  public boolean isReady() {
    // The renderer never blocks playback.
    return true;
  }

  @Override
  public boolean isEnded() {
    // The renderer is not tied to the media timeline.
    return false;
  }

  @Override
  public void render(long positionUs, long elapsedRealtimeUs) {
    AssSession current = session;
    if (current != null) {
      current.onClockTick(positionUs);
    }
  }
}
