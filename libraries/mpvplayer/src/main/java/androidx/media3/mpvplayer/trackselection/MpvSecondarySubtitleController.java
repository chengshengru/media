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
package androidx.media3.mpvplayer.trackselection;

import static androidx.media3.mpvplayer.nativebridge.MpvConstants.VALUE_AUTO;
import static androidx.media3.mpvplayer.nativebridge.MpvConstants.VALUE_NO;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Selects and describes the secondary text track of an mpv backed player.
 *
 * <p>The mpv player presents a second subtitle track through libmpv's own {@code secondary-sid}
 * option, so unlike the Exo/libass controller there is no renderer side-channel to handshake here:
 * this class only derives the primary selection from the player and translates the secondary
 * selection into that option.
 *
 * <p>The public surface mirrors {@code androidx.media3.exoplayer.libass.LibassSubtitleController} so
 * both engines expose the same contract to the application.
 *
 * <p>All reads are derived, never assumed: the primary override and the candidate list are
 * recomputed from the player on every call.
 */
public final class MpvSecondarySubtitleController {

  /** The mpv option this controller owns. */
  public static final String OPTION_SECONDARY_SID = "secondary-sid";

  private static final Comparator<TrackSelectionOverride> OVERRIDE_COMPARATOR =
      MpvSecondarySubtitleController::compareOverrides;

  private final Host host;
  @Nullable private TrackSelectionOverride explicitOverride;
  private boolean autoSelectionEnabled = true;
  @Nullable private String appliedValue;

  public MpvSecondarySubtitleController(Host host) {
    this.host = host;
  }

  /**
   * Returns the text track the primary renderer is using.
   *
   * <p>An explicit override from {@link TrackSelectionParameters} wins; when the player has none,
   * the first text track the player currently knows about is reported.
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

  /** Returns the secondary override that was explicitly requested, or {@code null}. */
  @Nullable
  public TrackSelectionOverride getSecondaryTextTrackSelectionOverride() {
    return explicitOverride;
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
   * Returns whether no secondary track is expected to be presented.
   *
   * <p>The secondary track is suppressed once the application has turned off both automatic
   * selection and an explicit selection, because in that state {@code secondary-sid} is off.
   */
  public boolean isSecondaryTextTrackSuppressed() {
    return !autoSelectionEnabled && explicitOverride == null;
  }

  /** Returns whether automatic secondary text track selection is enabled. */
  public boolean isSecondaryTextTrackAutoSelectionEnabled() {
    return autoSelectionEnabled;
  }

  /**
   * Sets the secondary text track to present.
   *
   * @param override The override to apply, or {@code null} to fall back to the automatic selection.
   */
  public void setSecondaryTextTrackSelectionOverride(@Nullable TrackSelectionOverride override) {
    explicitOverride = override;
    applyValue(resolveValue(override));
  }

  /**
   * Enables or disables automatic secondary text track selection.
   *
   * <p>When enabled and no explicit track is pinned, libmpv picks the secondary track itself
   * ({@code secondary-sid=auto}). When disabled, the secondary track is turned off unless the
   * application pinned one.
   */
  public void setSecondaryTextTrackAutoSelectionEnabled(boolean enabled) {
    autoSelectionEnabled = enabled;
    applyValue(resolveValue(explicitOverride));
  }

  /** Turns the secondary track off and clears any explicit selection. */
  public void resetSecondaryTextTrackSelection() {
    explicitOverride = null;
    autoSelectionEnabled = false;
    applyValue(VALUE_NO);
  }

  /**
   * Forgets the value last written, so the next change is pushed again.
   *
   * <p>Call when the native session ended: the option survives a native restart but the track ids
   * it referred to do not.
   */
  public void onNativeSessionEnded() {
    appliedValue = null;
  }

  private String resolveValue(@Nullable TrackSelectionOverride override) {
    if (override == null) {
      return autoSelectionEnabled ? VALUE_AUTO : VALUE_NO;
    }
    int trackId = resolveTrackId(override);
    return trackId == C.INDEX_UNSET ? VALUE_NO : String.valueOf(trackId);
  }

  private void applyValue(String value) {
    if (value.equals(appliedValue)) {
      return;
    }
    appliedValue = value;
    host.setStringOptionOrProperty(OPTION_SECONDARY_SID, value);
  }

  private static int resolveTrackId(TrackSelectionOverride override) {
    if (override.trackIndices.isEmpty()) {
      return C.INDEX_UNSET;
    }
    Format format = override.mediaTrackGroup.getFormat(override.trackIndices.get(0));
    return MpvTrackMapper.parseTrackId(format.id);
  }

  private List<TrackSelectionOverride> textOverridesFromParameters() {
    List<TrackSelectionOverride> result = new ArrayList<>();
    for (TrackSelectionOverride override : host.getParameters().overrides.values()) {
      if (override.getType() == C.TRACK_TYPE_TEXT) {
        result.add(override);
      }
    }
    Collections.sort(result, OVERRIDE_COMPARATOR);
    return result;
  }

  private List<TrackSelectionOverride> textGroupsAsOverrides() {
    List<TrackSelectionOverride> result = new ArrayList<>();
    for (Tracks.Group group : host.getTracks().getGroups()) {
      // Only text groups the player can actually present are offered as a selection: an
      // unsupported group would be accepted by the parameters and then silently never render.
      if (group.getType() != C.TRACK_TYPE_TEXT || group.length == 0 || !group.isSupported()) {
        continue;
      }
      result.add(new TrackSelectionOverride(group.getMediaTrackGroup(), 0));
    }
    Collections.sort(result, OVERRIDE_COMPARATOR);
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

  /** The player state and option channel this controller drives. */
  public interface Host {

    Tracks getTracks();

    TrackSelectionParameters getParameters();

    void setStringOptionOrProperty(String name, String value);
  }
}
