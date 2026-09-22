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

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Fonts belong to one foreground media source, never a process-wide font directory. */
final class AssFontSet {

  static final int MAX_FONT_BYTES = 16 * 1024 * 1024;
  static final int MAX_TOTAL_BYTES = 32 * 1024 * 1024;
  static final int MAX_FONTS = 64;

  /** Immutable, transfer-owned view of the accumulated fonts. */
  static final class Snapshot {

    private final String[] names;
    private final byte[][] data;
    private final int bytes;

    Snapshot(String[] names, byte[][] data, int bytes) {
      this.names = names;
      this.data = data;
      this.bytes = bytes;
    }

    String[] names() {
      return names;
    }

    byte[][] data() {
      return data;
    }

    int bytes() {
      return bytes;
    }
  }

  static final Snapshot EMPTY = new Snapshot(new String[0], new byte[0][], 0);

  private static final class Font {

    private final String name;
    private final byte[] data;

    Font(String name, byte[] data) {
      this.name = name;
      this.data = data;
    }
  }

  private final Map<String, Font> fonts = new LinkedHashMap<>();
  private final Consumer<AssFontSet> changed;
  private Snapshot snapshot = EMPTY;
  private String failure = "";
  private boolean closed;

  AssFontSet(Consumer<AssFontSet> changed) {
    this.changed = changed;
  }

  synchronized boolean canRead(int size) {
    return !closed && failure.isEmpty() && size > 0 && size <= MAX_FONT_BYTES;
  }

  void add(String name, byte[] data) {
    String digest;
    try {
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
      StringBuilder key = new StringBuilder(64);
      for (byte b : hash) {
        key.append(Character.forDigit((b >>> 4) & 15, 16))
            .append(Character.forDigit(b & 15, 16));
      }
      digest = key.toString();
    } catch (NoSuchAlgorithmException error) {
      throw new IllegalStateException(error);
    }
    synchronized (this) {
      if (closed || !failure.isEmpty() || fonts.containsKey(digest)) {
        return;
      }
      if (data.length == 0
          || data.length > MAX_FONT_BYTES
          || fonts.size() >= MAX_FONTS
          || data.length > MAX_TOTAL_BYTES - snapshot.bytes()) {
        failure = "font-budget";
      } else {
        // Ownership transfers from the extractor. Neither side mutates font bytes.
        fonts.put(digest, new Font(name == null ? "attachment" : name, data));
        String[] names = new String[fonts.size()];
        byte[][] bytes = new byte[fonts.size()][];
        int index = 0;
        int total = 0;
        for (Font font : fonts.values()) {
          names[index] = font.name;
          bytes[index++] = font.data;
          total += font.data.length;
        }
        snapshot = new Snapshot(names, bytes, total);
      }
    }
    changed.accept(this);
  }

  void reject() {
    synchronized (this) {
      if (closed || !failure.isEmpty()) {
        return;
      }
      failure = "font-budget";
    }
    changed.accept(this);
  }

  synchronized Snapshot snapshot() {
    return snapshot;
  }

  synchronized String failure() {
    return failure;
  }

  synchronized void close() {
    closed = true;
    fonts.clear();
    snapshot = EMPTY;
  }
}
