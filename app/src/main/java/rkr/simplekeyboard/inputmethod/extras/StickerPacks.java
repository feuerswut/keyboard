package rkr.simplekeyboard.inputmethod.extras;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Sticker packs: zip import, optional signature check, storage in the app's private files.
 *
 * A pack is a zip of images (png, webp, gif, jpg). Optional extras:
 *   pack.json  {"id": "...", "name": "...", "stickers": [{"file": "a.webp", "sha256": "hex"}]}
 *   pack.sig   ECDSA P-256 / SHA-256 signature (DER, as written by openssl) over pack.json's bytes
 *   title.txt  pack name (WhatsApp .wastickers zips)
 * A pack counts as signed only if pack.sig verifies against a key in assets/sticker_keys.txt;
 * then only the files listed in pack.json, with matching hashes, are imported.
 * Names inside the zip are never used as file paths: stickers are stored as 000.webp, 001.png...
 */
final class StickerPacks {
    static final int MAX_STICKERS = 200;
    private static final long MAX_FILE_BYTES = 2L << 20;
    private static final long MAX_TOTAL_BYTES = 50L << 20;
    private static final int MAX_ENTRIES = 2000;
    private static final List<String> IMAGE_TYPES = Arrays.asList("png", "webp", "gif", "jpg", "jpeg");

    static final class Pack {
        final File mDir;
        final String mId;
        final String mName;
        final String mSigner; // null when not signed by a trusted key
        final List<File> mStickers;

        Pack(final File dir, final String id, final String name, final String signer, final List<File> stickers) {
            mDir = dir; mId = id; mName = name; mSigner = signer; mStickers = stickers;
        }
    }

    static File root(final Context context) {
        return new File(context.getFilesDir(), "stickers");
    }

    static List<Pack> list(final Context context) {
        final List<Pack> packs = new ArrayList<>();
        final File[] dirs = root(context).listFiles();
        if (dirs == null) return packs;
        Arrays.sort(dirs);
        for (final File dir : dirs) {
            if (dir.getName().startsWith(".")) continue; // unfinished import
            final Properties info = new Properties();
            try (InputStream in = new FileInputStream(new File(dir, "info.properties"))) {
                info.load(in);
            } catch (IOException e) {
                continue; // broken pack
            }
            final File[] files = dir.listFiles((d, n) -> IMAGE_TYPES.contains(extension(n)));
            if (files == null || files.length == 0) continue;
            Arrays.sort(files);
            packs.add(new Pack(dir, dir.getName(), info.getProperty("name", dir.getName()),
                    info.getProperty("signer"), Arrays.asList(files)));
        }
        return packs;
    }

    static void delete(final File dir) {
        final File[] files = dir.listFiles();
        if (files != null) for (final File f : files) f.delete();
        dir.delete();
    }

    /** Reads a zip into a staging folder. Call {@link #install} to keep it or {@link #delete} to drop it. */
    static Pack read(final Context context, final InputStream input, final String fallbackName)
            throws IOException {
        final File[] old = root(context).listFiles((d, n) -> n.startsWith(".import-"));
        if (old != null) for (final File dir : old) delete(dir); // left over from an aborted import
        final File staging = new File(root(context), ".import-" + System.nanoTime());
        if (!staging.mkdirs()) throw new IOException("cannot create " + staging);
        try {
            return readInto(context, staging, input, fallbackName);
        } catch (IOException | RuntimeException e) {
            delete(staging);
            throw e;
        }
    }

    private static Pack readInto(final Context context, final File staging, final InputStream input,
            final String fallbackName) throws IOException {
        byte[] manifest = null, signature = null;
        String title = null;
        final TreeMap<String, File> images = new TreeMap<>(); // zip entry name -> staged file
        final Map<String, String> hashes = new HashMap<>();
        long total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new IOException("too many files in zip");
                if (entry.isDirectory()) continue;
                final String name = entry.getName();
                final String base = name.substring(name.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
                if (base.equals("pack.json")) {
                    manifest = readSmall(zip, 256 << 10);
                } else if (base.equals("pack.sig")) {
                    signature = readSmall(zip, 4 << 10);
                } else if (base.equals("title.txt")) {
                    title = new String(readSmall(zip, 1 << 10), StandardCharsets.UTF_8).trim();
                } else if (IMAGE_TYPES.contains(extension(base)) && images.size() < MAX_STICKERS * 2) {
                    if (images.containsKey(name)) throw new IOException("duplicate file " + name);
                    final File out = new File(staging, String.format(Locale.ROOT, "in%04d.%s",
                            images.size(), extension(base)));
                    final MessageDigest sha = sha256();
                    total += copy(zip, out, sha, MAX_TOTAL_BYTES - total);
                    images.put(name, out);
                    hashes.put(name, hex(sha.digest()));
                }
            }
        }

        String id, name, signer = null;
        final List<File> picked = new ArrayList<>();
        if (manifest != null) {
            if (signature != null) signer = verify(context, manifest, signature);
            try {
                final JSONObject json = new JSONObject(new String(manifest, StandardCharsets.UTF_8));
                id = json.optString("id", "");
                name = json.optString("name", fallbackName);
                final JSONArray list = json.getJSONArray("stickers");
                for (int i = 0; i < list.length() && picked.size() < MAX_STICKERS; i++) {
                    final JSONObject item = list.getJSONObject(i);
                    final String file = item.getString("file");
                    final File staged = images.get(file);
                    if (staged == null) throw new IOException("missing file " + file);
                    final String hash = item.optString("sha256", "");
                    if ((signer != null || !hash.isEmpty()) && !hash.equalsIgnoreCase(hashes.get(file))) {
                        throw new IOException("hash mismatch for " + file);
                    }
                    picked.add(staged);
                }
            } catch (JSONException e) {
                throw new IOException("bad pack.json: " + e.getMessage());
            }
        } else {
            id = "";
            name = title != null && !title.isEmpty() ? title : fallbackName;
            for (final Map.Entry<String, File> e : images.entrySet()) {
                // WhatsApp packs carry a small tray icon that is not a sticker.
                if (e.getKey().toLowerCase(Locale.ROOT).contains("tray")) continue;
                if (picked.size() < MAX_STICKERS) picked.add(e.getValue());
            }
        }
        if (picked.isEmpty()) throw new IOException("no stickers in zip");
        for (final File f : images.values()) if (!picked.contains(f)) f.delete();
        final List<File> stickers = new ArrayList<>(); // final names keep the pack's order
        for (final File f : picked) {
            final File to = new File(staging, String.format(Locale.ROOT, "%03d.%s",
                    stickers.size(), extension(f.getName())));
            if (!f.renameTo(to)) throw new IOException("cannot rename " + f);
            stickers.add(to);
        }

        id = id.replaceAll("[^A-Za-z0-9_-]", "");
        if (id.isEmpty()) id = hex(sha256().digest(name.getBytes(StandardCharsets.UTF_8))).substring(0, 12);
        if (id.length() > 64) id = id.substring(0, 64);
        // Unsigned packs live in their own namespace, so they can never replace a signed one.
        id = (signer != null ? "s-" : "u-") + id;
        if (name.length() > 60) name = name.substring(0, 60);

        final Properties info = new Properties();
        info.setProperty("name", name);
        if (signer != null) info.setProperty("signer", signer);
        try (OutputStream out = new FileOutputStream(new File(staging, "info.properties"))) {
            info.store(out, null);
        }
        return new Pack(staging, id, name, signer, stickers);
    }

    /** Moves a staged pack into place, replacing an older pack with the same id. Returns false on failure. */
    static boolean install(final Context context, final Pack staged) {
        final File target = new File(root(context), staged.mId);
        if (target.exists()) delete(target);
        return staged.mDir.renameTo(target);
    }

    /** Returns the label of the trusted key that made {@code signature}, or null. */
    private static String verify(final Context context, final byte[] data, final byte[] signature)
            throws IOException {
        try (BufferedReader keys = new BufferedReader(new InputStreamReader(
                context.getAssets().open("sticker_keys.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = keys.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                final String[] parts = line.split("\\s+", 2);
                try {
                    final Signature verifier = Signature.getInstance("SHA256withECDSA");
                    verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(
                            new X509EncodedKeySpec(Base64.decode(parts[0], Base64.DEFAULT))));
                    verifier.update(data);
                    if (verifier.verify(signature)) return parts.length > 1 ? parts[1] : "trusted key";
                } catch (Exception e) {
                    // Malformed key line or signature: treat as "not signed by this key".
                }
            }
        }
        return null;
    }

    private static byte[] readSmall(final InputStream in, final int max) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max) throw new IOException("file too large");
        }
        return out.toByteArray();
    }

    private static long copy(final InputStream in, final File file, final MessageDigest sha,
            final long budget) throws IOException {
        long size = 0;
        try (OutputStream out = new FileOutputStream(file)) {
            final byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                size += n;
                if (size > MAX_FILE_BYTES || size > budget) throw new IOException("sticker too large");
                out.write(buf, 0, n);
                sha.update(buf, 0, n);
            }
        }
        return size;
    }

    static String extension(final String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    static String mimeType(final String name) {
        final String ext = extension(name);
        return "image/" + (ext.equals("jpg") ? "jpeg" : ext);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(final byte[] bytes) {
        final StringBuilder sb = new StringBuilder();
        for (final byte b : bytes) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }
}
