package com.manvajar.lostinthecloudalram.group;

import com.manvajar.lostinthecloudalram.ble.PacketCodec;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java codec for compact offline group QR payloads and collision-free member ID selection.
 *
 * <p>Format: {@code lc1://<8-hex-group-id>/<url-encoded-group-name>}.
 *
 * <p><b>Why no member ID is stored inside the QR:</b> if two family members scan the same QR code,
 * baking a fixed member slot into the QR causes both phones to broadcast the same ID and overwrite
 * each other. Instead, each joining phone picks a random unused member ID in {@code 1..254}.
 */
public final class QrPayloadCodec {

    public static final String SCHEME_PREFIX = "lc1://";
    public static final int MAX_RAW_PAYLOAD_CHARS = 256;
    public static final int MAX_GROUP_NAME_CHARS = 32;
    public static final String DEFAULT_GROUP_NAME = "Family Group";

    public static final class GroupInvite {
        public final int groupId;
        public final String groupName;

        public GroupInvite(int groupId, String groupName) {
            this.groupId = groupId;
            this.groupName = groupName;
        }
    }

    private QrPayloadCodec() {
    }

    public static String encode(int groupId, String groupName) {
        String hex = String.format(Locale.US, "%08X", groupId);
        String cleanName = sanitizeGroupName(groupName);
        String encodedName;
        try {
            encodedName = URLEncoder.encode(cleanName, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
        return SCHEME_PREFIX + hex + "/" + encodedName;
    }

    public static GroupInvite decode(String rawPayload) {
        if (rawPayload == null || rawPayload.length() > MAX_RAW_PAYLOAD_CHARS) {
            return null;
        }
        String trimmed = rawPayload.replace("\u200B", "").replace("\uFEFF", "").trim();
        if (trimmed.isEmpty()
                || !trimmed.regionMatches(true, 0, SCHEME_PREFIX, 0, SCHEME_PREFIX.length())) {
            return null;
        }
        String rest = trimmed.substring(SCHEME_PREFIX.length());
        int slash = rest.indexOf('/');
        String hexPart = slash >= 0 ? rest.substring(0, slash) : rest;
        String namePart = slash >= 0 ? rest.substring(slash + 1) : "";

        Integer groupId = PacketCodec.parseGroupCode(hexPart);
        if (groupId == null || groupId == 0) {
            return null;
        }

        String groupName;
        if (namePart.isEmpty()) {
            groupName = DEFAULT_GROUP_NAME;
        } else {
            try {
                groupName = sanitizeGroupName(URLDecoder.decode(namePart, "UTF-8"));
            } catch (IllegalArgumentException | UnsupportedEncodingException e) {
                groupName = DEFAULT_GROUP_NAME;
            }
        }
        return new GroupInvite(groupId, groupName);
    }

    public static int generateRandomGroupId(SecureRandom random) {
        int id = 0;
        while (id == 0) {
            id = random.nextInt();
        }
        return id;
    }

    public static int generateRandomMemberId(SecureRandom random, Set<Integer> takenIds) {
        int min = PacketCodec.MIN_MEMBER_ID;
        int max = PacketCodec.MAX_MEMBER_ID;
        int span = max - min + 1;

        if (takenIds != null && takenIds.size() >= span) {
            throw new IllegalStateException("All 254 member ID slots are occupied");
        }

        for (int attempt = 0; attempt < 64; attempt++) {
            int candidate = min + random.nextInt(span);
            if (takenIds == null || !takenIds.contains(candidate)) {
                return candidate;
            }
        }

        // Guaranteed fallback scan if the group is nearly full
        for (int candidate = min; candidate <= max; candidate++) {
            if (takenIds == null || !takenIds.contains(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("All 254 member ID slots are occupied");
    }

    public static int chooseAlternativeMemberId(
            int currentId,
            Set<Integer> seenRemoteIds,
            SecureRandom random) {
        java.util.HashSet<Integer> blocked = new java.util.HashSet<>();
        blocked.add(currentId);
        if (seenRemoteIds != null) {
            blocked.addAll(seenRemoteIds);
        }
        return generateRandomMemberId(random, blocked);
    }

    public static String sanitizeGroupName(String raw) {
        String clean = sanitizeDisplayText(raw, MAX_GROUP_NAME_CHARS);
        return clean.isEmpty() ? DEFAULT_GROUP_NAME : clean;
    }

    /** Strips control characters and Unicode bidi-override spoofing characters. */
    public static String sanitizeDisplayText(String raw, int maxChars) {
        if (raw == null || maxChars <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), maxChars * 2));
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7F
                    || (c >= '\u202A' && c <= '\u202E')
                    || (c >= '\u2066' && c <= '\u2069')
                    || c == '\u200E' || c == '\u200F') {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String collapsed = sb.toString().trim().replaceAll("\\s+", " ");
        if (collapsed.isEmpty()) {
            return "";
        }
        return collapsed.length() > maxChars ? collapsed.substring(0, maxChars).trim() : collapsed;
    }
}
