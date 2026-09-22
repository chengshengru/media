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

import static com.google.common.truth.Truth.assertThat;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class MpvSecondarySubtitleControllerTest {

  private static final String SECONDARY_SID = MpvSecondarySubtitleController.OPTION_SECONDARY_SID;

  @Test
  public void defaultState_doesNotWriteAndIsNotSuppressed() {
    FakeHost host = new FakeHost();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    assertThat(controller.isSecondaryTextTrackAutoSelectionEnabled()).isTrue();
    assertThat(controller.isSecondaryTextTrackSuppressed()).isFalse();
    assertThat(controller.getSecondaryTextTrackSelectionOverride()).isNull();
    assertThat(host.values).isEmpty();
  }

  @Test
  public void autoSelectionDisabled_writesNoAndSuppresses() {
    FakeHost host = new FakeHost();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    controller.setSecondaryTextTrackAutoSelectionEnabled(false);

    assertThat(host.values).containsEntry(SECONDARY_SID, "no");
    assertThat(controller.isSecondaryTextTrackSuppressed()).isTrue();
  }

  @Test
  public void autoSelectionEnabled_writesAutoAndUnsuppresses() {
    FakeHost host = new FakeHost();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    controller.setSecondaryTextTrackAutoSelectionEnabled(true);

    assertThat(host.values).containsEntry(SECONDARY_SID, "auto");
    assertThat(controller.isSecondaryTextTrackSuppressed()).isFalse();
  }

  @Test
  public void explicitOverride_writesTheMpvTrackId() {
    FakeHost host = new FakeHost();
    host.tracks = textTracks("3", "5");
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    controller.setSecondaryTextTrackSelectionOverride(overrideFor(host.tracks, "5"));

    assertThat(host.values).containsEntry(SECONDARY_SID, "5");
    assertThat(controller.getSecondaryTextTrackSelectionOverride()).isNotNull();
    assertThat(controller.isSecondaryTextTrackSuppressed()).isFalse();
  }

  @Test
  public void explicitOverrideWithUnknownId_fallsBackToOff() {
    FakeHost host = new FakeHost();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);
    TrackSelectionOverride override =
        new TrackSelectionOverride(
            new TrackGroup("mpv-text-x", new Format.Builder().setId("x").build()), 0);

    controller.setSecondaryTextTrackSelectionOverride(override);

    assertThat(host.values).containsEntry(SECONDARY_SID, "no");
  }

  @Test
  public void reset_writesNoAndClearsTheExplicitOverride() {
    FakeHost host = new FakeHost();
    host.tracks = textTracks("3");
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);
    controller.setSecondaryTextTrackSelectionOverride(overrideFor(host.tracks, "3"));

    controller.resetSecondaryTextTrackSelection();

    assertThat(host.values).containsEntry(SECONDARY_SID, "no");
    assertThat(controller.getSecondaryTextTrackSelectionOverride()).isNull();
  }

  @Test
  public void explicitOverride_winsOverAutoSelection() {
    FakeHost host = new FakeHost();
    host.tracks = textTracks("3", "5");
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    controller.setSecondaryTextTrackSelectionOverride(overrideFor(host.tracks, "5"));
    controller.setSecondaryTextTrackAutoSelectionEnabled(false);

    assertThat(host.values).containsEntry(SECONDARY_SID, "5");
    assertThat(controller.isSecondaryTextTrackSuppressed()).isFalse();
  }

  @Test
  public void repeatedValue_isWrittenOnlyOnce() {
    FakeHost host = new FakeHost();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    controller.setSecondaryTextTrackAutoSelectionEnabled(false);
    controller.setSecondaryTextTrackAutoSelectionEnabled(false);

    assertThat(host.writes).isEqualTo(1);
  }

  @Test
  public void candidates_excludeThePrimaryTrackAndFollowGroupOrder() {
    FakeHost host = new FakeHost();
    host.tracks = textTracks("2", "3", "5");
    host.parameters =
        TrackSelectionParameters.DEFAULT
            .buildUpon()
            .addOverride(overrideFor(host.tracks, "2"))
            .build();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);

    assertThat(controller.getPrimaryTextTrackSelectionOverride()).isNotNull();
    assertThat(controller.getPrimaryTextTrackSelectionOverride().mediaTrackGroup.id)
        .isEqualTo("mpv-text-2");
    assertThat(idsOf(controller.getSecondaryTextTrackSelectionOverrides()))
        .containsExactly("mpv-text-3", "mpv-text-5")
        .inOrder();
  }

  @Test
  public void sessionEnd_forgetsTheAppliedValue() {
    FakeHost host = new FakeHost();
    MpvSecondarySubtitleController controller = new MpvSecondarySubtitleController(host);
    controller.setSecondaryTextTrackAutoSelectionEnabled(false);

    controller.onNativeSessionEnded();
    controller.setSecondaryTextTrackAutoSelectionEnabled(false);

    assertThat(host.writes).isEqualTo(2);
  }

  private static List<String> idsOf(List<TrackSelectionOverride> overrides) {
    List<String> ids = new ArrayList<>(overrides.size());
    for (TrackSelectionOverride override : overrides) {
      ids.add(override.mediaTrackGroup.id);
    }
    return ids;
  }

  private static TrackSelectionOverride overrideFor(Tracks tracks, String id) {
    for (Tracks.Group group : tracks.getGroups()) {
      if (("mpv-text-" + id).equals(group.getMediaTrackGroup().id)) {
        return new TrackSelectionOverride(group.getMediaTrackGroup(), 0);
      }
    }
    throw new IllegalArgumentException("No track " + id);
  }

  private static Tracks textTracks(String... ids) {
    List<Tracks.Group> groups = new ArrayList<>(ids.length);
    for (String id : ids) {
      Format format = new Format.Builder().setId(id).setSampleMimeType(MimeTypes.TEXT_SSA).build();
      groups.add(
          new Tracks.Group(
              new TrackGroup("mpv-text-" + id, format),
              false,
              new int[] {C.FORMAT_HANDLED},
              new boolean[] {false}));
    }
    return new Tracks(groups);
  }

  private static final class FakeHost implements MpvSecondarySubtitleController.Host {

    final Map<String, String> values = new HashMap<>();
    int writes;
    Tracks tracks = Tracks.EMPTY;
    TrackSelectionParameters parameters = TrackSelectionParameters.DEFAULT;

    @Override
    public Tracks getTracks() {
      return tracks;
    }

    @Override
    public TrackSelectionParameters getParameters() {
      return parameters;
    }

    @Override
    public void setStringOptionOrProperty(String name, String value) {
      writes++;
      values.put(name, value);
    }
  }
}
