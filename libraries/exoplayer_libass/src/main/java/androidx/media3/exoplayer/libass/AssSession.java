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
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.text.TextRenderer;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * One engine-owned, optional ASS session. Playback callbacks only publish bounded input or time.
 * A single lazy worker owns libass, EGL and all native teardown. UI detach retains the full script.
 *
 * <p>The class is a port of the reference standalone implementation, adapted so that:
 *
 * <ul>
 *   <li>the native renderer is only created from the caller supplied {@link LibassConfiguration}
 *       (the packaged library rejects a null fontconfig), so no {@link Context} is required unless
 *       the configuration omits the fontconfig path;
 *   <li>subtitle position and font scale are owned by this session and applied by {@link
 *       AssSurfaceHost} to the overlay view;
 *   <li>Java 8 language level, matching the Media3 build configuration.
 * </ul>
 */
@UnstableApi
final class AssSession implements TextRenderer.Observer {

  /** Lifecycle state of the side-channel, as published to the UI. */
  enum State {
    COMPAT,
    PREPARING,
    ACTIVE,
    FALLBACK,
    DISABLED
  }

  private static final String TAG = "ExoAss";
  private static final long FRAME_INTERVAL_NS = 16_666_667L;

  private final LibassConfiguration configuration;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Object lock = new Object();
  private final Runnable workerTask = this::drain;
  private final Runnable uiTask = this::refreshHost;
  private final long[] renderTimes = new long[4096];
  private final long[] uploadTimes = new long[4096];
  private final long[] swapTimes = new long[4096];
  private final long[] nativeStats = new long[6];

  @Nullable private volatile Context context;
  @Nullable private TextRenderer.Stream stream;
  @Nullable private TextRenderer.Stream displayingStream;
  @Nullable private Format videoFormat;
  @Nullable private byte[] script;
  @Nullable private AssPacketInput packets;
  @Nullable private AssFontSet fonts;
  @Nullable private AssSurfaceHost host;
  @Nullable private Surface surface;
  @Nullable private HandlerThread thread;
  @Nullable private Handler worker;

  private int width;
  private int height;
  private long generation;
  private long surfaceEpoch;
  private long layoutEpoch;
  private long policyEpoch;
  private long revision;
  private long clockVersion;
  private long positionUs = C.TIME_UNSET;
  private long textOffsetUs;
  private long handledRevision = -1;
  private long handledClock = -1;
  private boolean enabled = true;
  private boolean ended;
  private boolean released;
  private boolean releaseComplete;
  private boolean posted;
  private boolean running;
  private boolean uiPosted;
  private boolean nativeAlive;
  private boolean tunneling;
  private State state = State.COMPAT;
  private String failure = "";
  private long frames;
  private long scripts;
  private long staleFrames;
  private long maxRenderUs;
  private long renderedTimeMs;

  private volatile float bottomPositionFraction = 1f;
  private volatile float secondaryBottomPositionFraction = 1f;
  private volatile float fontScale = 1f;
  private volatile boolean fontScaleApplied;

  // Worker-only state. None of these fields is accessed by the UI/playback threads.
  private long handle;
  private long loadedStream = -1;
  private long connectedSurfaceEpoch = -1;
  private long renderedRevision = -1;
  private long submittedRevision = -1;
  private volatile long lastStartNs;
  @Nullable private String fontConfig;
  private boolean generatedFontConfig;
  @Nullable private AssFontSet.Snapshot loadedFonts;
  private int loadedPacketCount;
  private int slowFrames;

  /** Returns a session, or {@code null} when the platform cannot run the native renderer. */
  @Nullable
  static AssSession createIfEnabled(LibassConfiguration configuration, boolean enabled) {
    return enabled && LibassNative.isSupported() ? new AssSession(configuration) : null;
  }

  AssSession(LibassConfiguration configuration) {
    this.configuration = configuration;
  }

  /**
   * Supplies the context used to synthesise a fontconfig file when {@link
   * LibassConfiguration#fontConfig()} is {@code null}.
   *
   * <p>The packaged native renderer refuses to initialise without a fontconfig path. Supplying a
   * context is optional: callers that always provide a fontconfig path never need this, and a
   * session that never receives one simply stays in the compatible path.
   */
  void attachContext(Context newContext) {
    this.context = newContext.getApplicationContext();
  }

  boolean isAvailable() {
    return LibassNative.isSupported();
  }

  LibassConfiguration configuration() {
    return configuration;
  }

  float bottomPositionFraction() {
    return bottomPositionFraction;
  }

  float secondaryBottomPositionFraction() {
    return secondaryBottomPositionFraction;
  }

  float fontScale() {
    return fontScaleApplied ? fontScale : 1f;
  }

  /**
   * Sets the fraction of the overlay height at which the composed ASS frame is anchored.
   *
   * <p>{@code 1} keeps libass' own placement, smaller values raise the whole frame. The value is
   * owned here and read by {@link AssSurfaceHost} when it lays the overlay out.
   */
  void setBottomPositionFraction(float fraction) {
    if (fraction == bottomPositionFraction) {
      return;
    }
    this.bottomPositionFraction = clampFraction(fraction);
    synchronized (lock) {
      layoutEpoch++;
      invalidateLocked();
    }
  }

  void setSecondaryBottomPositionFraction(float fraction) {
    if (fraction == secondaryBottomPositionFraction) {
      return;
    }
    this.secondaryBottomPositionFraction = clampFraction(fraction);
    synchronized (lock) {
      layoutEpoch++;
      invalidateLocked();
    }
  }

  /**
   * Sets the font scale applied to the overlay.
   *
   * @param scale The scale factor, clamped to {@code [0.5, 3]}.
   * @param apply Whether the scale is currently active. When {@code false} the session keeps the
   *     value but renders unscaled, which is how the application toggles the setting without losing
   *     the user's choice.
   */
  void setFontScale(float scale, boolean apply) {
    float clamped = Math.max(0.5f, Math.min(3f, scale));
    if (clamped == fontScale && apply == fontScaleApplied) {
      return;
    }
    fontScale = clamped;
    fontScaleApplied = apply;
    synchronized (lock) {
      layoutEpoch++;
      invalidateLocked();
    }
  }

  /** Sets whether the video is routed through an audio tunneling path. */
  void setTunnelingEnabled(boolean tunneling) {
    synchronized (lock) {
      if (this.tunneling == tunneling) {
        return;
      }
      this.tunneling = tunneling;
      policyEpoch++;
      invalidateLocked();
    }
  }

  /**
   * Called for each foreground source; preload factories do not have this session.
   *
   * @return The font set the MediaSource extractors must feed, or {@code null} when the session is
   *     disabled or already released.
   */
  @Nullable
  AssFontSet beginMediaFonts() {
    synchronized (lock) {
      if (fonts != null) {
        fonts.close();
      }
      fonts = enabled && !released ? new AssFontSet(this::onFontsChanged) : null;
      stream = null;
      displayingStream = null;
      script = null;
      packets = null;
      videoFormat = null;
      failure = "";
      invalidateLocked();
      return fonts;
    }
  }

  private void onFontsChanged(AssFontSet changed) {
    synchronized (lock) {
      if (released || fonts != changed) {
        return;
      }
      if (!changed.failure().isEmpty()) {
        failLocked(changed.failure());
      } else {
        invalidateLocked();
      }
    }
  }

  void attach(PlayerView view) {
    checkMain();
    synchronized (lock) {
      if (released || host != null && host.view() == view) {
        return;
      }
    }
    detach();
    synchronized (lock) {
      host = new AssSurfaceHost(this, view);
      postUiLocked();
    }
  }

  void detach() {
    checkMain();
    AssSurfaceHost previous;
    synchronized (lock) {
      previous = host;
    }
    if (previous != null) {
      previous.release();
    }
    synchronized (lock) {
      host = null;
      surface = null;
      surfaceEpoch++;
      invalidateLocked();
    }
  }

  /** Session kill switch; immediately restores compatible Cue output without recreating Exo. */
  void setEnabled(boolean enabled) {
    synchronized (lock) {
      if (released || this.enabled == enabled) {
        return;
      }
      this.enabled = enabled;
      policyEpoch++;
      if (enabled) {
        failure = fonts == null ? "" : fonts.failure();
      }
      invalidateLocked();
    }
  }

  void release() {
    checkMain();
    detach();
    synchronized (lock) {
      if (released) {
        return;
      }
      released = true;
      if (fonts != null) {
        fonts.close();
      }
      fonts = null;
      script = null;
      packets = null;
      stream = null;
      invalidateLocked();
      if (worker == null) {
        releaseComplete = true;
      }
    }
  }

  /**
   * Publishers the renderer clock to the session.
   *
   * <p>Called by the libass clock renderer for every playback iteration. It keeps the overlay in
   * step with the renderer clock on deviceless tracks, where the text renderer never runs.
   */
  void onClockTick(long positionUs) {
    synchronized (lock) {
      if (released || stream == null || positionUs == C.TIME_UNSET) {
        return;
      }
      boolean control = this.positionUs == C.TIME_UNSET;
      if (this.positionUs == positionUs && !control) {
        return;
      }
      this.positionUs = positionUs;
      clockVersion++;
      scheduleLocked(control);
    }
  }

  /** Called by a multicast of the existing video metadata listener, without replacing analytics. */
  void onVideoFrame(Format format) {
    synchronized (lock) {
      if (released || format.equals(videoFormat)) {
        return;
      }
      videoFormat = format;
      layoutEpoch++;
      invalidateLocked();
    }
  }

  @Override
  public void onStream(TextRenderer.Stream stream, long generation) {
    synchronized (lock) {
      if (released) {
        return;
      }
      this.stream = stream;
      this.generation = generation;
      displayingStream = null;
      script = null;
      packets = isPacketized(stream.format) ? new AssPacketInput() : null;
      ended = false;
      positionUs = C.TIME_UNSET;
      failure = fonts == null ? "" : fonts.failure();
      Log.i(
          TAG,
          "input stream="
              + stream.sequence
              + " kind="
              + (packets != null
                  ? "media3-ssa"
                  : isExternal(stream.format) ? "full-ass" : "compat"));
      invalidateLocked();
    }
  }

  @Override
  public void onReset(TextRenderer.Stream stream, long generation, long positionUs) {
    synchronized (lock) {
      if (released || this.stream == null || this.stream.sequence != stream.sequence) {
        return;
      }
      this.generation = generation;
      this.positionUs = positionUs;
      displayingStream = stream;
      ended = false;
      // Complete scripts and already received packets remain available across seeks.
      // Repeated Matroska preroll is deduplicated by its original ReadOrder.
      invalidateLocked();
    }
  }

  @Override
  public void onSample(
      TextRenderer.Stream stream, long generation, Format format, ByteBuffer data, long timeUs) {
    synchronized (lock) {
      if (released
          || this.stream == null
          || this.stream.sequence != stream.sequence
          || generation != this.generation
          || !failure.isEmpty()) {
        return;
      }
      try {
        if (packets != null && isPacketized(format)) {
          if (data.hasRemaining() && packets.add(data, timeUs, stream.offsetUs)) {
            // Events are retained in order, not coalesced like clock notifications.
            // Keep the last presented frame visible while appending the next event.
            clockVersion++;
            scheduleLocked(true);
          }
          return;
        }
        if (!isExternal(format) || script != null) {
          return;
        }
        // At most one complete file is retained per selected stream. Seeks may redeliver it.
        // No event/header/font queue uses a latest-wins policy.
        script = AssInput.copy(data);
        scripts++;
        invalidateLocked();
      } catch (IllegalArgumentException | ArithmeticException error) {
        failLocked(error.getMessage());
      }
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
    synchronized (lock) {
      if (released
          || stream == null
          || stream.sequence != readingStream.sequence
          || generation != this.generation) {
        return;
      }
      boolean control =
          this.ended != ended
              || this.displayingStream != displayingStream
              || this.textOffsetUs != textOffsetUs;
      boolean changed = this.positionUs != positionUs || control;
      this.displayingStream = displayingStream;
      this.positionUs = positionUs;
      this.textOffsetUs = textOffsetUs;
      this.ended = ended;
      if (control) {
        invalidateLocked();
      }
      if (changed) {
        clockVersion++;
        // Actual renderer media time freezes on pause/buffering and already includes speed.
        // There is no UI position polling or independent extrapolating timer.
        scheduleLocked(false);
      }
    }
  }

  @Override
  public void onCues(
      @Nullable TextRenderer.Stream displayingStream, long generation, CueGroup cues) {
    // The original TextRenderer still delivers every CueGroup to PlayerView. Its SubtitleView
    // stays current while hidden, so restoration needs no seek, network reload or reparse.
  }

  @Override
  public void onDisabled(long generation) {
    synchronized (lock) {
      if (released) {
        return;
      }
      this.generation = generation;
      stream = null;
      displayingStream = null;
      script = null;
      packets = null;
      ended = false;
      invalidateLocked();
    }
  }

  void setSurface(
      AssSurfaceHost owner, @Nullable Surface surface, int width, int height, boolean recreated) {
    checkMain();
    synchronized (lock) {
      if (host != owner || released) {
        return;
      }
      boolean replaced = this.surface != surface || recreated;
      boolean resized = this.width != width || this.height != height;
      if (!replaced && !resized) {
        return;
      }
      this.surface = surface;
      this.width = width;
      this.height = height;
      if (replaced) {
        surfaceEpoch++;
      }
      if (resized) {
        layoutEpoch++;
      }
      invalidateLocked();
    }
  }

  private static boolean isExternal(Format format) {
    return MimeTypes.TEXT_SSA.equals(format.sampleMimeType)
        && format.cryptoType == C.CRYPTO_TYPE_NONE
        && format.initializationData.isEmpty()
        && AssInput.isExternalId(format.id);
  }

  private static boolean isPacketized(Format format) {
    return MimeTypes.TEXT_SSA.equals(format.sampleMimeType)
        && format.cryptoType == C.CRYPTO_TYPE_NONE
        && AssPacketInput.matches(format.initializationData);
  }

  private boolean admittedLocked() {
    if (!enabled
        || released
        || ended
        || stream == null
        || !(isExternal(stream.format) || isPacketized(stream.format))
        || !failure.isEmpty()
        || tunneling
        || videoFormat == null) {
      return false;
    }
    return AssVideoPolicy.supports(videoFormat);
  }

  private boolean renderableLocked() {
    return admittedLocked()
        && (script != null || packets != null && packets.size() > 0)
        && surface != null
        && width > 0
        && height > 0
        && positionUs != C.TIME_UNSET
        && displayingStream != null
        && displayingStream.sequence == stream.sequence;
  }

  private void invalidateLocked() {
    revision++;
    state =
        released || !enabled || stream == null
            ? State.DISABLED
            : !failure.isEmpty()
                ? State.FALLBACK
                : admittedLocked() ? State.PREPARING : State.COMPAT;
    postUiLocked();
    scheduleLocked(true);
  }

  private void failLocked(String reason) {
    failure = reason == null ? "unknown" : reason;
    Log.w(TAG, "fallback reason=" + failure + " generation=" + generation);
    invalidateLocked();
  }

  private void scheduleLocked(boolean control) {
    if (!control && !renderableLocked()) {
      return;
    }
    if (worker == null) {
      if (!renderableLocked()) {
        return;
      }
      // Rendering is foreground playback work. BACKGROUND also applies Android's
      // background scheduling policy; it is not just a label for a non-UI thread.
      thread = new HandlerThread("ExoAss", Process.THREAD_PRIORITY_DEFAULT);
      thread.start();
      worker = new Handler(thread.getLooper());
    }
    if (running || posted) {
      return;
    }
    posted = true;
    long delayMs =
        control
            ? 0
            : Math.max(
                0, (lastStartNs + FRAME_INTERVAL_NS - System.nanoTime() + 999_999) / 1_000_000);
    worker.postDelayed(workerTask, delayMs);
  }

  private void postUiLocked() {
    if (uiPosted) {
      return;
    }
    uiPosted = true;
    main.post(uiTask);
  }

  private void refreshHost() {
    checkMain();
    AssSurfaceHost current;
    boolean admitted;
    boolean active;
    synchronized (lock) {
      uiPosted = false;
      current = host;
      admitted = admittedLocked();
      active = state == State.ACTIVE;
    }
    if (current != null) {
      current.update(admitted, active);
    }
  }

  /** Immutable snapshot of everything the worker needs for one compose pass. */
  private static final class Request {

    final long revision;
    final long clockVersion;
    final long stream;
    final long generation;
    final long surfaceEpoch;
    final long layoutEpoch;
    final long policyEpoch;
    final boolean admitted;
    final boolean renderable;
    final boolean released;
    @Nullable final byte[] script;
    final boolean packetized;
    final List<AssPacketInput.Packet> chunks;
    final int packetCount;
    @Nullable final Surface surface;
    final int width;
    final int height;
    @Nullable final Format video;
    final long positionUs;
    final long streamOffsetUs;
    final long textOffsetUs;
    final AssFontSet.Snapshot fonts;

    Request(
        long revision,
        long clockVersion,
        long stream,
        long generation,
        long surfaceEpoch,
        long layoutEpoch,
        long policyEpoch,
        boolean admitted,
        boolean renderable,
        boolean released,
        @Nullable byte[] script,
        boolean packetized,
        List<AssPacketInput.Packet> chunks,
        int packetCount,
        @Nullable Surface surface,
        int width,
        int height,
        @Nullable Format video,
        long positionUs,
        long streamOffsetUs,
        long textOffsetUs,
        AssFontSet.Snapshot fonts) {
      this.revision = revision;
      this.clockVersion = clockVersion;
      this.stream = stream;
      this.generation = generation;
      this.surfaceEpoch = surfaceEpoch;
      this.layoutEpoch = layoutEpoch;
      this.policyEpoch = policyEpoch;
      this.admitted = admitted;
      this.renderable = renderable;
      this.released = released;
      this.script = script;
      this.packetized = packetized;
      this.chunks = chunks;
      this.packetCount = packetCount;
      this.surface = surface;
      this.width = width;
      this.height = height;
      this.video = video;
      this.positionUs = positionUs;
      this.streamOffsetUs = streamOffsetUs;
      this.textOffsetUs = textOffsetUs;
      this.fonts = fonts;
    }
  }

  private Request requestLocked() {
    AssFontSet.Snapshot currentFonts = fonts == null ? AssFontSet.EMPTY : fonts.snapshot();
    boolean replay =
        handle == 0 || stream == null || loadedStream != stream.sequence || loadedFonts != currentFonts;
    List<AssPacketInput.Packet> chunks =
        packets == null ? Collections.<AssPacketInput.Packet>emptyList() : packets.after(replay ? 0 : loadedPacketCount);
    return new Request(
        revision,
        clockVersion,
        stream == null ? -1 : stream.sequence,
        generation,
        surfaceEpoch,
        layoutEpoch,
        policyEpoch,
        admittedLocked(),
        renderableLocked(),
        released,
        packets == null ? script : stream.format.initializationData.get(1),
        packets != null,
        chunks,
        packets == null ? 0 : packets.size(),
        surface,
        width,
        height,
        videoFormat,
        positionUs,
        stream == null ? 0 : stream.offsetUs,
        textOffsetUs,
        currentFonts);
  }

  private void drain() {
    Request request;
    synchronized (lock) {
      posted = false;
      running = true;
      request = requestLocked();
    }
    try {
      if (request.released
          || !request.admitted
          || handle != 0 && (loadedStream != request.stream || loadedFonts != request.fonts)) {
        destroyNative();
      }
      if (request.released) {
        return;
      }
      if (!request.renderable) {
        if (handle != 0 && connectedSurfaceEpoch != request.surfaceEpoch) {
          AssNative.setSurface(handle, null);
          connectedSurfaceEpoch = request.surfaceEpoch;
        }
        return;
      }
      if (handle == 0) {
        AssNative.ensureLoaded();
        String configPath = configuration.fontConfig();
        generatedFontConfig = false;
        if (configPath == null) {
          Context currentContext = context;
          if (currentContext == null) {
            throw new IllegalStateException("no-font-config");
          }
          configPath = AssFonts.prepare(currentContext);
          generatedFontConfig = true;
        }
        fontConfig = configPath;
        handle = AssNative.create(configPath, request.fonts.names(), request.fonts.data());
        if (handle == 0) {
          throw new IllegalStateException("native-init");
        }
        loadedFonts = request.fonts;
        synchronized (lock) {
          nativeAlive = true;
        }
      }
      if (loadedStream != request.stream) {
        boolean loaded =
            request.packetized
                ? AssNative.loadHeader(handle, AssInput.normalizeHeader(request.script))
                : AssNative.load(handle, AssInput.normalize(request.script));
        if (!loaded) {
          throw new IllegalStateException("script-rejected");
        }
        loadedStream = request.stream;
        loadedPacketCount = 0;
      }
      for (AssPacketInput.Packet packet : request.chunks) {
        if (!AssNative.chunk(handle, packet.data(), packet.startMs(), packet.durationMs())) {
          throw new IllegalStateException("packet-rejected");
        }
      }
      loadedPacketCount = request.packetCount;
      if (connectedSurfaceEpoch != request.surfaceEpoch) {
        if (!AssNative.setSurface(handle, request.surface)) {
          throw new IllegalStateException("surface-init");
        }
        connectedSurfaceEpoch = request.surfaceEpoch;
      }
      long timeMs = AssInput.timeMs(request.positionUs, request.streamOffsetUs, request.textOffsetUs);
      int space = AssVideoPolicy.colorSpace(request.video);
      int range = AssVideoPolicy.colorRange(request.video);
      double aspect =
          request.video.pixelWidthHeightRatio > 0 ? request.video.pixelWidthHeightRatio : 1.0;
      lastStartNs = System.nanoTime();
      int result =
          AssNative.render(
              handle,
              timeMs,
              request.width,
              request.height,
              request.video.width,
              request.video.height,
              aspect,
              space,
              range,
              renderedRevision != request.revision,
              nativeStats);
      if (result < 0) {
        throw new IllegalStateException(result == -2 ? "render-budget" : "render-surface");
      }
      renderedRevision = request.revision;
      synchronized (lock) {
        int slot = (int) (frames % renderTimes.length);
        renderTimes[slot] = nativeStats[0];
        uploadTimes[slot] = nativeStats[1];
        swapTimes[slot] = nativeStats[2];
        frames++;
        maxRenderUs = Math.max(maxRenderUs, nativeStats[0]);
        renderedTimeMs = timeMs;
        if (revision != request.revision || released) {
          staleFrames++;
          return;
        }
        slowFrames = nativeStats[0] + nativeStats[1] > 33_334 ? slowFrames + 1 : 0;
        if (nativeStats[0] > 100_000 || slowFrames >= 3) {
          failLocked("render-time-budget");
          return;
        }
      }
      if (result > 0 && submittedRevision != request.revision) {
        submittedRevision = request.revision;
        final Request submitted = request;
        main.post(
            () -> {
              synchronized (lock) {
                if (released || revision != submitted.revision || !renderableLocked()) {
                  return;
                }
                state = State.ACTIVE;
                Log.i(
                    TAG,
                    "active stream="
                        + submitted.stream
                        + " generation="
                        + submitted.generation
                        + " surface="
                        + submitted.surfaceEpoch
                        + " layout="
                        + submitted.layoutEpoch
                        + " input="
                        + (submitted.packetized ? "media3-ssa" : "full-ass")
                        + " packets="
                        + submitted.packetCount
                        + " fonts="
                        + submitted.fonts.names().length);
                postUiLocked();
              }
            });
      }
    } catch (Exception | LinkageError error) {
      synchronized (lock) {
        if (!released && revision == request.revision) {
          failLocked(error.getMessage());
        }
      }
    } finally {
      synchronized (lock) {
        running = false;
        handledRevision = request.revision;
        handledClock = request.clockVersion;
        if (request.released) {
          releaseComplete = true;
          if (thread != null) {
            thread.quitSafely();
          }
          Log.i(TAG, "released frames=" + frames + " stale=" + staleFrames);
        } else if (revision != handledRevision || clockVersion != handledClock) {
          scheduleLocked(revision != handledRevision);
        }
      }
    }
  }

  private void destroyNative() {
    if (handle != 0) {
      AssNative.destroy(handle);
    }
    handle = 0;
    loadedStream = -1;
    connectedSurfaceEpoch = -1;
    renderedRevision = -1;
    submittedRevision = -1;
    loadedFonts = null;
    loadedPacketCount = 0;
    slowFrames = 0;
    // Only a fontconfig this session synthesised may be removed; a caller supplied one is owned by
    // the caller and may be shared with the MPV engine.
    if (generatedFontConfig && fontConfig != null) {
      new File(fontConfig).delete();
    }
    generatedFontConfig = false;
    fontConfig = null;
    synchronized (lock) {
      nativeAlive = false;
    }
  }

  /** Immutable diagnostics snapshot of the side-channel. */
  static final class Diagnostics {

    final State state;
    final String failure;
    final long frames;
    final long renderP95Us;
    final long uploadP95Us;
    final long swapP95Us;
    final long maxRenderUs;
    final long staleFrames;
    final long scripts;
    final long timeMs;
    final long generation;
    final long surfaceEpoch;
    final long layoutEpoch;
    final long stream;
    final boolean nativeAlive;
    final boolean releaseComplete;
    final boolean workerAlive;
    final int workerTid;
    final int fontCount;
    final int fontBytes;
    final int packetCount;
    final int packetBytes;

    Diagnostics(
        State state,
        String failure,
        long frames,
        long renderP95Us,
        long uploadP95Us,
        long swapP95Us,
        long maxRenderUs,
        long staleFrames,
        long scripts,
        long timeMs,
        long generation,
        long surfaceEpoch,
        long layoutEpoch,
        long stream,
        boolean nativeAlive,
        boolean releaseComplete,
        boolean workerAlive,
        int workerTid,
        int fontCount,
        int fontBytes,
        int packetCount,
        int packetBytes) {
      this.state = state;
      this.failure = failure;
      this.frames = frames;
      this.renderP95Us = renderP95Us;
      this.uploadP95Us = uploadP95Us;
      this.swapP95Us = swapP95Us;
      this.maxRenderUs = maxRenderUs;
      this.staleFrames = staleFrames;
      this.scripts = scripts;
      this.timeMs = timeMs;
      this.generation = generation;
      this.surfaceEpoch = surfaceEpoch;
      this.layoutEpoch = layoutEpoch;
      this.stream = stream;
      this.nativeAlive = nativeAlive;
      this.releaseComplete = releaseComplete;
      this.workerAlive = workerAlive;
      this.workerTid = workerTid;
      this.fontCount = fontCount;
      this.fontBytes = fontBytes;
      this.packetCount = packetCount;
      this.packetBytes = packetBytes;
    }
  }

  Diagnostics diagnostics() {
    synchronized (lock) {
      int count = (int) Math.min(frames, renderTimes.length);
      AssFontSet.Snapshot currentFonts = fonts == null ? AssFontSet.EMPTY : fonts.snapshot();
      return new Diagnostics(
          state,
          failure,
          frames,
          percentile(renderTimes, count),
          percentile(uploadTimes, count),
          percentile(swapTimes, count),
          maxRenderUs,
          staleFrames,
          scripts,
          renderedTimeMs,
          generation,
          surfaceEpoch,
          layoutEpoch,
          stream == null ? -1 : stream.sequence,
          nativeAlive,
          releaseComplete,
          thread != null && thread.isAlive(),
          thread == null ? -1 : thread.getThreadId(),
          currentFonts.names().length,
          currentFonts.bytes(),
          packets == null ? 0 : packets.size(),
          packets == null ? 0 : packets.bytes());
    }
  }

  private static long percentile(long[] values, int count) {
    if (count == 0) {
      return 0;
    }
    long[] copy = Arrays.copyOf(values, count);
    Arrays.sort(copy);
    return copy[Math.min(count - 1, (int) Math.ceil(count * .95) - 1)];
  }

  private static float clampFraction(float fraction) {
    if (Float.isNaN(fraction)) {
      return 1f;
    }
    return Math.max(0f, Math.min(1f, fraction));
  }

  private static void checkMain() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("ASS host requires main thread");
    }
  }
}
