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
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.Assertions;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.text.SecondaryTextOutput;
import androidx.media3.exoplayer.trackselection.SecondaryTextTrackSelector;
import androidx.media3.exoplayer.trackselection.TrackSelector;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Selects and describes the text tracks of a libass enabled player.
 *
 * <p>The controller owns three things:
 *
 * <ul>
 *   <li>the <b>side-channel handshake</b>: it attaches the {@link AssSession} to the {@link
 *       SecondaryTextOutput} the application installed as a text renderer's output, which is what
 *       makes that renderer publish its samples to libass;
 *   <li>the <b>primary</b> text selection, read back from the player's {@link
 *       androidx.media3.common.TrackSelectionParameters};
 *   <li>the <b>secondary</b> text selection, which this class applies as an explicit override so
 *       that a second text renderer can present a second track at the same time.
 * </ul>
 *
 * <p>All state is derived, never assumed: {@link #getPrimaryTextTrackSelectionOverride()} and
 * {@link #getSecondaryTextTrackSelectionOverrides()} are recomputed from the player on every call,
 * so the caller always sees the selection the player actually has.
 *
 * <p>The class may be used from any thread that may call the {@link Player} it was created with.
 */
@UnstableApi
public final class LibassSubtitleController {

  private final Player player;
  private final LibassPlaybackSession playbackSession;
  private final SecondaryTextTrackSelector.Factory trackSelectorFactory;
  @Nullable private final SecondaryTextOutput secondaryTextOutput;

  @Nullable private TrackSelectionOverride appliedSecondaryOverride;
  @Nullable private TrackSelectionOverride explicitSecondaryOverride;
  private boolean autoSelectionEnabled = true;
  private boolean closed;

  /**
   * @param player The player the overlay renders for.
   * @param playbackSession The owning session.
   * @param trackSelectorFactory The factory the application used to create its track selectors.
   * @param secondaryTextOutput The output the application passed to the text renderer that should
   *     publish to libass, or {@code null} to leave the side-channel detached.
   */
  public LibassSubtitleController(
      Player player,
      LibassPlaybackSession playbackSession,
      SecondaryTextTrackSelector.Factory trackSelectorFactory,
      @Nullable SecondaryTextOutput secondaryTextOutput) {
    this.player = Assertions.checkNotNull(player);
    this.playbackSession = Assertions.checkNotNull(playbackSession);
    this.trackSelectorFactory = Assertions.checkNotNull(trackSelectorFactory);
    this.secondaryTextOutput = secondaryTextOutput;
    if (secondaryTextOutput != null) {
      secondaryTextOutput.setDelegate(playbackSession.getAssSession());
    }
  }

  /**
   * Returns the text track the primary (compatible) renderer is using.
   *
   * <p>An explicit override from {@link androidx.media3.common.TrackSelectionParameters} wins; when
   * the player has none, the first text track group the player currently knows about is reported.
   */
  @Nullable
  public TrackSelectionOverride getPrimaryTextTrackSelectionOverride() {
    List<TrackSelectionOverride> overrides = textOverridesFromParameters();
    if (!overrides.isEmpty()) {
      return overrides.get(0);
    }
    List<TrackSelectionOverride> candidates = textGroupsAsOverrides();
    return candidates.isEmpty() ? null : candidates.get(0);
  }

  /** Returns the secondary text override that was explicitly requested, or {@code null}. */
  @Nullable
  public TrackSelectionOverride getSecondaryTextTrackSelectionOverride() {
    return explicitSecondaryOverride;
  }

  /**
   * Returns every text track that could serve as the secondary track.
   *
   * <p>The primary track is excluded: showing the same track twice is never useful and would double
   * the rendered text.
   */
  public List<TrackSelectionOverride> getSecondaryTextTrackSelectionOverrides() {
    TrackSelectionOverride primary = getPrimaryTextTrackSelectionOverride();
    TrackGroup primaryGroup = primary == null ? null : primary.mediaTrackGroup;
    List<TrackSelectionOverride> candidates = textGroupsAsOverrides();
    List<TrackSelectionOverride> result = new ArrayList<>(candidates.size());
    for (TrackSelectionOverride candidate : candidates) {
      if (primaryGroup == null || !primaryGroup.equals(candidate.mediaTrackGroup)) {
        result.add(candidate);
      }
    }
    return Collections.unmodifiableList(result);
  }

  /**
   * Returns whether the compatible view must not draw the secondary track.
   *
   * <p>The secondary track is suppressed once the application has turned off both automatic
   * selection and an explicit selection, because in that state nothing is expected to present it
   * and drawing it would duplicate whatever the overlay already shows.
   */
  public boolean isSecondaryTextTrackSuppressed() {
    return !autoSelectionEnabled && explicitSecondaryOverride == null;
  }

  /**
   * Sets the secondary text track to present.
   *
   * @param override The override to apply, or {@code null} to remove the previously applied one.
   */
  public void setSecondaryTextTrackSelectionOverride(@Nullable TrackSelectionOverride override) {
    if (closed) {
      return;
    }
    explicitSecondaryOverride = override;
    applySecondaryOverride(override);
  }

  /**
   * Enables or disables automatic secondary text track selection.
   *
   * <p>When enabled and the application has not pinned a track, the first candidate that differs
   * from the primary track is applied. When disabled, the override this class applied is removed
   * and the secondary track is suppressed.
   */
  public void setSecondaryTextTrackAutoSelectionEnabled(boolean enabled) {
    if (closed || autoSelectionEnabled == enabled) {
      return;
    }
    autoSelectionEnabled = enabled;
    if (!enabled) {
      applySecondaryOverride(explicitSecondaryOverride);
      return;
    }
    if (explicitSecondaryOverride != null) {
      applySecondaryOverride(explicitSecondaryOverride);
      return;
    }
    List<TrackSelectionOverride> candidates = getSecondaryTextTrackSelectionOverrides();
    applySecondaryOverride(candidates.isEmpty() ? null : candidates.get(0));
  }

  /** Returns whether automatic secondary text track selection is enabled. */
  public boolean isSecondaryTextTrackAutoSelectionEnabled() {
    return autoSelectionEnabled;
  }

  /**
   * Detaches the side-channel and removes the override this controller applied.
   *
   * <p>Call after the player has been released. The primary text selection is never touched.
   */
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    applySecondaryOverride(null);
    explicitSecondaryOverride = null;
    if (secondaryTextOutput != null) {
      secondaryTextOutput.setDelegate(null);
    }
  }

  private void applySecondaryOverride(@Nullable TrackSelectionOverride override) {
    TrackSelectionOverride previous = appliedSecondaryOverride;
    if (previous == null && override == null) {
      return;
    }
    TrackSelectionParameters.Builder builder =
        player.getTrackSelectionParameters().buildUpon();
    if (previous != null) {
      builder.clearOverridesOfType(previous.getType());
      // Re-add the primary override when it was not ours, so switching the secondary track never
      // drops the track the user chose for the primary renderer.
      TrackSelectionOverride primary = getPrimaryTextTrackSelectionOverride();
      if (primary != null && !primary.equals(previous)) {
        builder.addOverride(primary);
      }
    }
    if (override != null) {
      builder.addOverride(override);
    }
    player.setTrackSelectionParameters(builder.build());
    appliedSecondaryOverride = override;
  }

  private List<TrackSelectionOverride> textOverridesFromParameters() {
    List<TrackSelectionOverride> result = new ArrayList<>();
    for (TrackSelectionOverride override : player.getTrackSelectionParameters().overrides.values()) {
      if (override.getType() == C.TRACK_TYPE_TEXT) {
        result.add(override);
      }
    }
    Collections.sort(result, LibassSubtitleController::compareOverrides);
    return result;
  }

  private List<TrackSelectionOverride> textGroupsAsOverrides() {
    List<TrackSelectionOverride> result = new ArrayList<>();
    for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
      // Only text groups the renderer can actually present are offered as a selection: an
      // unsupported group would be accepted by the parameters and then silently never render.
      if (group.getType() != C.TRACK_TYPE_TEXT || group.length == 0 || !group.isSupported()) {
        continue;
      }
      result.add(new TrackSelectionOverride(group.getMediaTrackGroup(), 0));
    }
    Collections.sort(result, LibassSubtitleController::compareOverrides);
    return result;
  }

  private static int compareOverrides(TrackSelectionOverride first, TrackSelectionOverride second) {
    String firstId = first.mediaTrackGroup.id;
    String secondId = second.mediaTrackGroup.id;
    if (firstId == null) {
      return secondId == null ? 0 : -1;
    }
    return secondId == null ? 1 : firstId.compareTo(secondId);
  }

  /** Returns the configuration this controller's session uses. */
  public LibassPlaybackSession getPlaybackSession() {
    return playbackSession;
  }

  /**
   * Returns the output the side-channel is attached to, or {@code null}.
   *
   * <p>A view controller uses this to receive the secondary track's compatible cues and present
   * them in a second {@code SubtitleView}.
   */
  @Nullable
  public SecondaryTextOutput getSecondaryTextOutput() {
    return secondaryTextOutput;
  }

  /**
   * Returns the track selectors the factory has created, for diagnostics.
   *
   * <p>A preload manager creates one selector per preload player, so the list can be longer than
   * one.
   */
  public List<TrackSelector> getCreatedTrackSelectors() {
    return trackSelectorFactory.getCreatedTrackSelectors();
  }
}
