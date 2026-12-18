package rkr.simplekeyboard.inputmethod.extras;

import android.content.Context;
import android.graphics.Paint;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private final List<String[]> mKeywords = new ArrayList<>(); // single words, for search
    private final List<String[]> mWhole = new ArrayList<>();    // whole keywords, for suggestions
    /** Emoji -> its five skin tone variants, for those that have them. */
    final Map<String, String[]> mTones = new HashMap<>();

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
                final String[] fields = line.split("\t", -1);
                if (group == null || fields.length < 2) continue;
                final String emoji = fields[0];
                // Skip emoji newer than the device's font (they would show as empty boxes).
                if (!paint.hasGlyph(emoji)) continue;
                group.mEmoji.add(emoji);
                mAll.add(emoji);
                final String keywords = normalize(fields[1]);
                mKeywords.add(keywords.split("[|\\s:,-]+"));
                mWhole.add(keywords.split("\\|"));
                if (fields.length > 2 && paint.hasGlyph(fields[2].split(" ")[0])) {
                    mTones.put(emoji, fields[2].split(" "));
                }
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

    /** Emoji that have {@code word} as one of their keywords, for suggestions while typing. */
    List<String> exact(final String word, final int max) {
        final String w = normalize(word);
        final List<String> found = new ArrayList<>();
        for (int i = 0; i < mAll.size() && found.size() < max; i++) {
            for (final String k : mWhole.get(i)) {
                if (k.equals(w)) {
                    found.add(mAll.get(i));
                    break;
                }
            }
        }
        return found;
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
