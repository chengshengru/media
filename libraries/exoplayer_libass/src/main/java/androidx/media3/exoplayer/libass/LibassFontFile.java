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

import androidx.media3.common.util.UnstableApi;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Reads the family name of a font file.
 *
 * <p>The Android platform only exposes font file metadata from API 29 ({@code
 * android.graphics.fonts.Font#getFontFamily()}), and only for system fonts. Side-loaded subtitle
 * fonts therefore have to be parsed directly. This class implements the small subset of the
 * OpenType {@code name} table lookup that is required, which keeps the class usable on every
 * supported API level and free of any font shaping dependency.
 *
 * <p>Both single fonts ({@code .ttf}, {@code .otf}) and font collections ({@code .ttc}, {@code
 * .otc}) are supported; for a collection the first contained font is inspected.
 */
@UnstableApi
public final class LibassFontFile {

  /** Upper bound of a font file this class is willing to parse. */
  private static final int MAX_FONT_BYTES = 64 * 1024 * 1024;

  private static final int TAG_TTCF = 0x74746366; // 'ttcf'
  private static final int TAG_NAME = 0x6E616D65; // 'name'

  private static final int NAME_ID_FAMILY = 1;
  private static final int NAME_ID_TYPOGRAPHIC_FAMILY = 16;

  private static final int PLATFORM_UNICODE = 0;
  private static final int PLATFORM_MACINTOSH = 1;
  private static final int PLATFORM_WINDOWS = 3;

  /**
   * Returns the family name of the font in {@code file}.
   *
   * @param file The font file.
   * @return The family name, or an empty string when the font contains no usable name record.
   * @throws IOException If the file cannot be read or does not contain a parseable font.
   */
  public static String getFamilyName(File file) throws IOException {
    if (file == null) {
      throw new IOException("font file is null");
    }
    long length = file.length();
    if (length <= 0 || length > MAX_FONT_BYTES) {
      throw new IOException("unusable font file size: " + length);
    }
    byte[] data = new byte[(int) length];
    try (InputStream input = new FileInputStream(file)) {
      int offset = 0;
      while (offset < data.length) {
        int read = input.read(data, offset, data.length - offset);
        if (read <= 0) {
          throw new IOException("truncated font file");
        }
        offset += read;
      }
    }
    String family = findFamilyName(data);
    return family == null ? "" : family;
  }

  private static String findFamilyName(byte[] data) throws IOException {
    if (data.length < 12) {
      throw new IOException("truncated font header");
    }
    int fontOffset = 0;
    if (readInt(data, 0) == TAG_TTCF) {
      int fontCount = readInt(data, 8);
      if (fontCount <= 0) {
        throw new IOException("empty font collection");
      }
      fontOffset = readInt(data, 12);
      if (fontOffset < 0 || fontOffset + 12 > data.length) {
        throw new IOException("truncated font collection");
      }
    }
    int tableCount = readUnsignedShort(data, fontOffset + 4);
    for (int i = 0; i < tableCount; i++) {
      int record = fontOffset + 12 + i * 16;
      if (record + 16 > data.length) {
        break;
      }
      if (readInt(data, record) != TAG_NAME) {
        continue;
      }
      int nameTableOffset = readInt(data, record + 8);
      if (nameTableOffset < 0 || nameTableOffset + 6 > data.length) {
        continue;
      }
      String candidate = findFamilyNameInTable(data, nameTableOffset);
      if (candidate != null) {
        return candidate;
      }
    }
    return null;
  }

  private static String findFamilyNameInTable(byte[] data, int tableOffset) {
    int recordCount = readUnsignedShort(data, tableOffset + 2);
    int stringsOffset = tableOffset + readUnsignedShort(data, tableOffset + 4);
    String best = null;
    int bestRank = -1;
    for (int i = 0; i < recordCount; i++) {
      int record = tableOffset + 6 + i * 12;
      if (record + 12 > data.length) {
        break;
      }
      int platformId = readUnsignedShort(data, record);
      int encodingId = readUnsignedShort(data, record + 2);
      int nameId = readUnsignedShort(data, record + 6);
      if (nameId != NAME_ID_FAMILY && nameId != NAME_ID_TYPOGRAPHIC_FAMILY) {
        continue;
      }
      int length = readUnsignedShort(data, record + 8);
      int offset = readInt(data, record + 10);
      if (length <= 0 || offset < 0) {
        continue;
      }
      int start = stringsOffset + offset;
      if (start < 0 || start + length > data.length) {
        continue;
      }
      int rank;
      Charset charset;
      if (platformId == PLATFORM_WINDOWS) {
        charset = StandardCharsets.UTF_16BE;
        rank = nameId == NAME_ID_TYPOGRAPHIC_FAMILY ? 3 : 2;
      } else if (platformId == PLATFORM_UNICODE) {
        charset = StandardCharsets.UTF_16BE;
        rank = nameId == NAME_ID_TYPOGRAPHIC_FAMILY ? 2 : 1;
      } else if (platformId == PLATFORM_MACINTOSH && encodingId == 0) {
        charset = StandardCharsets.US_ASCII;
        rank = 0;
      } else {
        continue;
      }
      String value = new String(data, start, length, charset).trim();
      if (value.isEmpty()) {
        continue;
      }
      if (rank > bestRank) {
        best = value;
        bestRank = rank;
      }
    }
    return best;
  }

  private static int readUnsignedShort(byte[] data, int offset) {
    if (offset < 0 || offset + 2 > data.length) {
      return 0;
    }
    return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
  }

  private static int readInt(byte[] data, int offset) {
    if (offset < 0 || offset + 4 > data.length) {
      return 0;
    }
    return ((data[offset] & 0xFF) << 24)
        | ((data[offset + 1] & 0xFF) << 16)
        | ((data[offset + 2] & 0xFF) << 8)
        | (data[offset + 3] & 0xFF);
  }

  private LibassFontFile() {}
}
