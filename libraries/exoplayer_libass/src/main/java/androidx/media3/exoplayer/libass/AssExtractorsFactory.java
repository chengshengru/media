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

import android.net.Uri;
import androidx.annotation.Nullable;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import java.util.List;
import java.util.Map;

/**
 * Wraps the application's {@link ExtractorsFactory} and substitutes the Matroska extractor with
 * {@link AssFontMatroskaExtractor}.
 *
 * <p>Only Matroska extractors are replaced. Every other extractor instance is forwarded unchanged,
 * so the wrapper cannot change how non-Matroska containers are parsed. When the owning session has
 * no font set (for example a preload factory that must not accumulate attachments) the delegate is
 * returned untouched.
 */
final class AssExtractorsFactory implements ExtractorsFactory {

  private final ExtractorsFactory delegate;
  @Nullable private final AssFontSet fonts;

  AssExtractorsFactory(ExtractorsFactory delegate, @Nullable AssFontSet fonts) {
    this.delegate = delegate;
    this.fonts = fonts;
  }

  @Override
  public Extractor[] createExtractors() {
    return wrap(delegate.createExtractors());
  }

  @Override
  public Extractor[] createExtractors(Uri uri, Map<String, List<String>> responseHeaders) {
    return wrap(delegate.createExtractors(uri, responseHeaders));
  }

  private Extractor[] wrap(Extractor[] extractors) {
    AssFontSet current = fonts;
    if (current == null) {
      return extractors;
    }
    Extractor[] wrapped = new Extractor[extractors.length];
    for (int i = 0; i < extractors.length; i++) {
      Extractor extractor = extractors[i];
      wrapped[i] =
          extractor instanceof MatroskaExtractor
              ? new AssFontMatroskaExtractor(
                  MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA, current)
              : extractor;
    }
    return wrapped;
  }
}
