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

import androidx.media3.common.ParserException;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.mkv.EbmlProcessor;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.extractor.text.DefaultSubtitleParserFactory;
import java.io.IOException;
import java.util.Locale;

/**
 * Matroska extractor that additionally harvests embedded font attachments for libass.
 *
 * <p>Media3 already parses the {@code Attachments} element family but discards the payload. This
 * subclass forwards font attachments to the session-scoped {@link AssFontSet} so that the native
 * renderer can resolve the families an embedded ASS script requests. Non-font attachments are
 * skipped without buffering, and any attachment that exceeds the font budget poisons the whole set
 * instead of silently dropping only that font.
 */
final class AssFontMatroskaExtractor extends MatroskaExtractor {

  private static final int ATTACHMENTS = 0x1941A469;
  private static final int ATTACHED_FILE = 0x61A7;
  private static final int FILE_NAME = 0x466E;
  private static final int FILE_MIME = 0x4660;
  private static final int FILE_DATA = 0x465C;

  private final AssFontSet fonts;
  private String name;
  private String mime;
  private byte[] data;
  private boolean rejected;

  /**
   * @param flags The {@link MatroskaExtractor.Flags}. {@link
   *     MatroskaExtractor#FLAG_EMIT_RAW_SUBTITLE_DATA} is required so that the ASS session receives
   *     the original SSA dialogue samples instead of transcoded cues.
   * @param fonts The font set of the session that owns this extractor.
   */
  AssFontMatroskaExtractor(int flags, AssFontSet fonts) {
    super(new DefaultSubtitleParserFactory(), flags);
    this.fonts = fonts;
  }

  @Override
  protected @EbmlProcessor.ElementType int getElementType(int id) {
    switch (id) {
      case ATTACHMENTS:
      case ATTACHED_FILE:
        return EbmlProcessor.ELEMENT_TYPE_MASTER;
      case FILE_NAME:
      case FILE_MIME:
        return EbmlProcessor.ELEMENT_TYPE_STRING;
      case FILE_DATA:
        return EbmlProcessor.ELEMENT_TYPE_BINARY;
      default:
        return super.getElementType(id);
    }
  }

  @Override
  protected boolean isLevel1Element(int id) {
    return super.isLevel1Element(id) || id == ATTACHMENTS;
  }

  @Override
  protected void startMasterElement(int id, long position, long size) throws ParserException {
    super.startMasterElement(id, position, size);
    if (id == ATTACHED_FILE) {
      name = null;
      mime = null;
      data = null;
      rejected = false;
    }
  }

  @Override
  protected void endMasterElement(int id) throws ParserException {
    if (id == ATTACHED_FILE) {
      if (isFont(name, mime)) {
        if (rejected) {
          fonts.reject();
        } else if (data != null) {
          fonts.add(name, data);
        }
      }
      name = null;
      mime = null;
      data = null;
    }
    super.endMasterElement(id);
  }

  @Override
  protected void stringElement(int id, String value) throws ParserException {
    if (id == FILE_NAME) {
      name = value.length() <= 512 ? value : "attachment";
    } else if (id == FILE_MIME) {
      mime = value;
    } else {
      super.stringElement(id, value);
    }
  }

  @Override
  protected void binaryElement(int id, int size, ExtractorInput input) throws IOException {
    if (id != FILE_DATA) {
      super.binaryElement(id, size, input);
      return;
    }
    // Matroska fields may arrive in any order; decide on the completed AttachedFile.
    if ((name != null && mime != null && !isFont(name, mime)) || !fonts.canRead(size)) {
      rejected = true;
      input.skipFully(size);
    } else {
      data = new byte[size];
      input.readFully(data, 0, size);
    }
  }

  private static boolean isFont(String name, String mime) {
    String type = mime == null ? "" : mime.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
    switch (type) {
      case "font/ttf":
      case "font/otf":
      case "font/sfnt":
      case "font/collection":
      case "font/woff":
      case "font/woff2":
      case "application/font-sfnt":
      case "application/font-woff":
      case "application/x-truetype-font":
      case "application/vnd.ms-opentype":
      case "application/x-font-ttf":
      case "application/x-font-otf":
        return true;
      default:
        // Fall through to the file name check.
    }
    String file = name == null ? "" : name.toLowerCase(Locale.ROOT);
    return file.endsWith(".ttf")
        || file.endsWith(".otf")
        || file.endsWith(".ttc")
        || file.endsWith(".otc")
        || file.endsWith(".woff")
        || file.endsWith(".woff2");
  }
}
