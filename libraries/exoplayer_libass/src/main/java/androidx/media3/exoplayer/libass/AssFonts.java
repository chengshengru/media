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
import android.graphics.fonts.Font;
import android.graphics.fonts.SystemFonts;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

/** Independent fontconfig state; no font downloads or MPV configuration ownership. */
final class AssFonts {

  private static final String[] SYSTEM_FONT_DIRECTORIES = {
    "/system/fonts", "/product/fonts", "/system_ext/fonts", "/vendor/fonts", "/odm/fonts"
  };

  /**
   * Writes a per-worker fontconfig file and returns its absolute path.
   *
   * <p>The file is deliberately unique per worker. Two sessions can therefore be torn down and
   * created concurrently without either observing a partially written configuration.
   */
  static String prepare(Context context) throws IOException {
    Set<File> directories = new LinkedHashSet<>();
    if (Build.VERSION.SDK_INT >= 29) {
      for (Font font : SystemFonts.getAvailableFonts()) {
        File file = font.getFile();
        if (file != null && file.canRead()) {
          directories.add(file.getParentFile());
        }
      }
    }
    for (String path : SYSTEM_FONT_DIRECTORIES) {
      File dir = new File(path);
      if (dir.isDirectory() && dir.canRead()) {
        directories.add(dir);
      }
    }
    if (directories.isEmpty()) {
      throw new IOException("no-readable-system-fonts");
    }
    File cache = new File(context.getCacheDir(), "exo-ass/fonts");
    if (!cache.isDirectory() && !cache.mkdirs()) {
      throw new IOException("font-cache-directory");
    }
    StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?><fontconfig>");
    for (File dir : directories) {
      xml.append("<dir>").append(escape(dir.getCanonicalPath())).append("</dir>");
    }
    xml.append("<cachedir>").append(escape(cache.getCanonicalPath())).append("</cachedir>");
    xml.append(
        "<alias><family>sans-serif</family><prefer><family>Roboto</family><family>Noto Sans"
            + "</family><family>Noto Sans CJK SC</family><family>Droid Sans Fallback</family>"
            + "</prefer></alias>");
    xml.append(
        "<alias><family>Arial</family><prefer><family>Liberation Sans</family><family>Roboto"
            + "</family></prefer></alias>");
    xml.append("</fontconfig>");
    File unique = File.createTempFile("fonts-", ".conf", cache);
    try (FileOutputStream output = new FileOutputStream(unique)) {
      output.write(xml.toString().getBytes(StandardCharsets.UTF_8));
    }
    return unique.getAbsolutePath();
  }

  private static String escape(String value) {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;");
  }

  private AssFonts() {}
}
