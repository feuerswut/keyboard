package rkr.simplekeyboard.inputmethod.extras;

import android.content.Context;
import android.graphics.Paint;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Emoji list and offline search over English and German keywords from assets/emoji.txt. */
final class EmojiData {
    static final class Group {
        final String mName;
        final List<String> mEmoji = new ArrayList<>();
        Group(final String name) { mName = name; }
    }

    final List<Group> mGroups = new ArrayList<>();
    private final List<String> mAll = new ArrayList<>();
    private final List<String[]> mKeywords = new ArrayList<>();

    EmojiData(final Context context) {
        final Paint paint = new Paint();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open("emoji.txt"), StandardCharsets.UTF_8))) {
            Group group = null;
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("=")) {
                    group = new Group(line.substring(1));
                    mGroups.add(group);
                    continue;
                }
                final int tab = line.indexOf('\t');
                if (group == null || tab <= 0) continue;
                final String emoji = line.substring(0, tab);
                // Skip emoji newer than the device's font (they would show as empty boxes).
                if (!paint.hasGlyph(emoji)) continue;
                group.mEmoji.add(emoji);
                mAll.add(emoji);
                mKeywords.add(normalize(line.substring(tab + 1)).split("[|\\s:,-]+"));
            }
        } catch (IOException e) {
            throw new IllegalStateException("emoji.txt missing", e);
        }
    }

    /** Lower case without accents, so "uber" finds "über". */
    static String normalize(final String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{Mn}", "");
    }

    /** Every word of the query must start a keyword; whole-word matches come first. */
    List<String> search(final String query, final int max) {
        final String[] words = normalize(query).trim().split("[\\s:,-]+");
        final List<String> exact = new ArrayList<>();
        final List<String> prefix = new ArrayList<>();
        if (words[0].isEmpty()) return exact;
        for (int i = 0; i < mAll.size() && exact.size() < max; i++) {
            int score = 2;
            for (final String word : words) {
                score = Math.min(score, match(mKeywords.get(i), word));
            }
            if (score == 2) exact.add(mAll.get(i));
            else if (score == 1) prefix.add(mAll.get(i));
        }
        exact.addAll(prefix);
        return exact.size() > max ? exact.subList(0, max) : exact;
    }

    /** 2: one of the words equals {@code word}, 1: one starts with it, 0: none. */
    private static int match(final String[] words, final String word) {
        int best = 0;
        for (final String w : words) {
            if (w.equals(word)) return 2;
            if (w.startsWith(word)) best = 1;
        }
        return best;
    }
}
