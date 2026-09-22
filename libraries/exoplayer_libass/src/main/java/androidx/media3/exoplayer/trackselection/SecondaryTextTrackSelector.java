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
package androidx.media3.exoplayer.trackselection;

import android.content.Context;
import androidx.media3.common.util.UnstableApi;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Track selector factory that additionally exposes the selectors it creates to the libass
 * side-channel.
 *
 * <p>The factory itself is a pure delegate: {@link #createTrackSelector(Context)} returns whatever
 * the wrapped factory returns. This is deliberate. {@link TrackSelector} is an abstract class whose
 * behaviour is defined by its concrete subclass (an application typically supplies a {@code
 * DefaultTrackSelector} subclass with its own renderer and decode preferences), so wrapping an
 * arbitrary instance is not meaningful — only the selector's owner can subclass it.
 *
 * <p>What this class adds is *reachability*: an application that installs the libass side-channel
 * passes this factory to {@link androidx.media3.exoplayer.libass.LibassSubtitleController}, which
 * can then inspect the selectors that were actually created, for example to decide whether a text
 * track is currently mapped and to compose the primary/secondary overrides it applies through
 * {@link androidx.media3.common.Player#setTrackSelectionParameters}.
 */
@UnstableApi
public final class SecondaryTextTrackSelector {

  /** Wraps an existing {@link TrackSelector.Factory} and records the selectors it creates. */
  public static final class Factory implements TrackSelector.Factory {

    private final TrackSelector.Factory delegate;
    private final CopyOnWriteArrayList<TrackSelector> createdTrackSelectors =
        new CopyOnWriteArrayList<>();

    public Factory(TrackSelector.Factory delegate) {
      if (delegate == null) {
        throw new NullPointerException("delegate");
      }
      this.delegate = delegate;
    }

    @Override
    public TrackSelector createTrackSelector(Context context) {
      TrackSelector selector = delegate.createTrackSelector(context);
      createdTrackSelectors.add(selector);
      return selector;
    }

    /**
     * Returns the track selectors created so far, oldest first.
     *
     * <p>A preload manager creates one selector per preload player, so the list can be longer than
     * one. Callers must not retain the returned references beyond their own lifetime.
     */
    public List<TrackSelector> getCreatedTrackSelectors() {
      return Collections.unmodifiableList(createdTrackSelectors);
    }

    /** Returns the most recently created track selector, or {@code null} when none exists yet. */
    public TrackSelector getLatestTrackSelector() {
      return createdTrackSelectors.isEmpty()
          ? null
          : createdTrackSelectors.get(createdTrackSelectors.size() - 1);
    }
  }

  private SecondaryTextTrackSelector() {}
}
