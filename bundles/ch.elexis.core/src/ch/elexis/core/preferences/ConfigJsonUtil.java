package ch.elexis.core.preferences;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ch.elexis.core.time.TimeUtil;

/**
 * Non-UI helper to transfer configuration entries (global {@code config} table or
 * per-user {@code userconfig} table) to and from JSON files. The file format is
 * identical to the myElexis REST API
 * ({@code /api/v1/management/config}, format {@code json-tree}), so files can be
 * exchanged in both directions:
 *
 * <pre>
 * {
 *   "last-modification-raw": 1730000000000,
 *   "last-modification": "2024-10-27T10:00:00",
 *   "user-contact-id": "...",              // only for userconfig exports
 *   "entries": { "agenda": { "farben": { "typ": { "Normal": "3a87ad" } } } }
 * }
 * </pre>
 *
 * On import, a bare flat or nested JSON object (without the envelope) is accepted
 * as well; metadata keys are ignored and a JSON {@code null} value means the entry
 * is deleted.
 *
 * Additionally a plain text whitelist (one key per line, {@code #} comments,
 * trailing {@code /} marks a prefix) can restrict which entries are transferred.
 */
public final class ConfigJsonUtil {

	/** envelope member holding the nested configuration tree */
	public static final String KEY_ENTRIES = "entries";
	public static final String KEY_LAST_MODIFICATION_RAW = "last-modification-raw";
	public static final String KEY_LAST_MODIFICATION = "last-modification";
	public static final String KEY_USER_CONTACT_ID = "user-contact-id";
	public static final String KEY_USER_CONTACT_IDS = "user-contact-ids";
	public static final String KEY_DRY_RUN = "dry-run";

	private static final Set<String> METADATA_KEYS = Set.of(KEY_LAST_MODIFICATION_RAW, KEY_LAST_MODIFICATION,
			KEY_USER_CONTACT_ID, KEY_USER_CONTACT_IDS, KEY_DRY_RUN);

	/** separator of nested keys in the config tables and the json tree */
	public static final String KEY_SEPARATOR = "/";
	/** line prefix marking a comment in a whitelist text file */
	public static final String WHITELIST_COMMENT_PREFIX = "#";

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private ConfigJsonUtil() {
	}

	/**
	 * Build the REST compatible json-tree envelope for the provided flat entries.
	 *
	 * @param entries                 flat key/value map, sorted ascending by key
	 * @param lastModificationEpochMs highest lastUpdate of the exported entries, may
	 *                                be <code>null</code>
	 * @param userContactId           owner id for userconfig exports,
	 *                                <code>null</code> for global config
	 * @return the root json object
	 */
	public static JsonObject toJsonTree(Map<String, String> entries, Long lastModificationEpochMs,
			String userContactId) {
		JsonObject root = new JsonObject();
		if (lastModificationEpochMs != null) {
			root.addProperty(KEY_LAST_MODIFICATION_RAW, lastModificationEpochMs);
			root.addProperty(KEY_LAST_MODIFICATION, TimeUtil.toLocalDateTime(lastModificationEpochMs).toString());
		}
		if (userContactId != null) {
			root.addProperty(KEY_USER_CONTACT_ID, userContactId);
		}
		JsonObject entriesObject = new JsonObject();
		for (Entry<String, String> entry : new TreeMap<>(entries).entrySet()) {
			nestedInsert(entriesObject, entry.getKey().split(KEY_SEPARATOR), entry.getValue());
		}
		root.add(KEY_ENTRIES, entriesObject);
		return root;
	}

	/**
	 * Same as {@link #toJsonTree(Map, Long, String)}, returning the pretty
	 * printed json string ready to be written to a file.
	 */
	public static String toJsonString(Map<String, String> entries, Long lastModificationEpochMs,
			String userContactId) {
		return GSON.toJson(toJsonTree(entries, lastModificationEpochMs, userContactId));
	}

	private static void nestedInsert(JsonObject root, String[] keys, String value) {
		JsonObject current = root;
		for (int i = 0; i < keys.length; i++) {
			String key = keys[i];
			if (i == keys.length - 1) {
				if (value == null) {
					current.add(key, JsonNull.INSTANCE);
				} else {
					current.addProperty(key, value);
				}
				return;
			}
			JsonElement child = current.get(key);
			if (child == null || !child.isJsonObject()) {
				child = new JsonObject();
				current.add(key, child);
			}
			current = child.getAsJsonObject();
		}
	}

	/**
	 * Flatten a json object into a flat key/value map, joining nested object names
	 * with {@value #KEY_SEPARATOR}. If the root contains an {@value #KEY_ENTRIES}
	 * member, only that subtree is flattened; otherwise the root itself is
	 * flattened. Metadata keys ({@value #KEY_LAST_MODIFICATION_RAW} etc.) at the
	 * root are skipped. A JSON {@code null} leaf maps to a <code>null</code> value
	 * (entry deletion on import).
	 *
	 * @param json the parsed json object
	 * @return flat map, iteration order follows the json order
	 */
	public static Map<String, String> flatten(JsonObject json) {
		Map<String, String> ret = new LinkedHashMap<>();
		JsonElement entries = json.has(KEY_ENTRIES) && json.get(KEY_ENTRIES).isJsonObject() ? json.get(KEY_ENTRIES)
				: json;
		flattenInto(entries.getAsJsonObject(), "", ret);
		return ret;
	}

	/**
	 * Parse a config json string (envelope with {@value #KEY_ENTRIES}, nested or
	 * flat) into a flat key/value map.
	 *
	 * @see #flatten(JsonObject)
	 */
	public static Map<String, String> parseConfigJson(String json) {
		return flatten(JsonParser.parseString(json).getAsJsonObject());
	}

	private static void flattenInto(JsonObject object, String prefix, Map<String, String> ret) {
		for (Entry<String, JsonElement> entry : object.entrySet()) {
			String key = prefix.isEmpty() ? entry.getKey() : prefix + KEY_SEPARATOR + entry.getKey();
			if (prefix.isEmpty() && METADATA_KEYS.contains(entry.getKey())) {
				continue;
			}
			JsonElement value = entry.getValue();
			if (value.isJsonObject()) {
				flattenInto(value.getAsJsonObject(), key, ret);
			} else if (value.isJsonNull()) {
				ret.put(key, null);
			} else {
				ret.put(key, value.getAsString());
			}
		}
	}

	/**
	 * Compute the changes applying {@code incoming} to {@code current} would
	 * produce, using the same change description format as the REST dry-run
	 * ({@code "new: x"} for new keys, {@code "old => new"} for changed keys, a
	 * <code>null</code> new value marks a deletion). Unchanged entries are not
	 * included.
	 *
	 * @param current  the currently stored flat entries
	 * @param incoming the entries to apply
	 * @return map of key to change description
	 */
	public static Map<String, String> diff(Map<String, String> current, Map<String, String> incoming) {
		Map<String, String> changes = new LinkedHashMap<>();
		for (Entry<String, String> entry : incoming.entrySet()) {
			String key = entry.getKey();
			String newValue = entry.getValue();
			String oldValue = current.get(key);
			if (oldValue == null) {
				if (newValue != null) {
					changes.put(key, "new: " + newValue);
				}
			} else if (!oldValue.equals(newValue)) {
				changes.put(key, oldValue + " => " + newValue);
			}
		}
		return changes;
	}

	/**
	 * Parse a whitelist text file content: one entry per line, blank lines and
	 * lines starting with {@value #WHITELIST_COMMENT_PREFIX} are ignored, lines are
	 * trimmed. An entry ending with {@value #KEY_SEPARATOR} is a prefix,
	 * otherwise an exact key.
	 *
	 * @param content file content, may be <code>null</code>
	 * @return the whitelist entries, never <code>null</code>
	 */
	public static List<String> parseWhitelist(String content) {
		List<String> ret = new ArrayList<>();
		if (content == null) {
			return ret;
		}
		for (String line : content.split("\\R")) {
			String trimmed = line.trim();
			if (trimmed.isEmpty() || trimmed.startsWith(WHITELIST_COMMENT_PREFIX)) {
				continue;
			}
			ret.add(trimmed);
		}
		return ret;
	}

	/**
	 * Load a whitelist text file (UTF-8).
	 *
	 * @see #parseWhitelist(String)
	 */
	public static List<String> loadWhitelist(File file) throws IOException {
		return parseWhitelist(Files.readString(file.toPath(), StandardCharsets.UTF_8));
	}

	/**
	 * Test if a key is covered by the whitelist. A <code>null</code> or empty
	 * whitelist matches every key.
	 */
	public static boolean matchesWhitelist(String key, List<String> whitelist) {
		if (whitelist == null || whitelist.isEmpty()) {
			return true;
		}
		for (String entry : whitelist) {
			if (entry.endsWith(KEY_SEPARATOR)) {
				if (key.startsWith(entry)) {
					return true;
				}
			} else if (key.equals(entry)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Filter the provided flat entries by the whitelist. A <code>null</code> or
	 * empty whitelist returns the entries unchanged.
	 */
	public static Map<String, String> applyWhitelist(Map<String, String> entries, List<String> whitelist) {
		if (whitelist == null || whitelist.isEmpty()) {
			return entries;
		}
		Map<String, String> ret = new LinkedHashMap<>();
		for (Entry<String, String> entry : entries.entrySet()) {
			if (matchesWhitelist(entry.getKey(), whitelist)) {
				ret.put(entry.getKey(), entry.getValue());
			}
		}
		return ret;
	}

	/**
	 * Write a json object pretty printed (UTF-8) to a file.
	 */
	public static void writeJsonToFile(JsonObject json, File file) throws IOException {
		Files.writeString(file.toPath(), GSON.toJson(json), StandardCharsets.UTF_8);
	}

	/**
	 * Read and parse a json object from a file (UTF-8).
	 */
	public static JsonObject readJsonFromFile(File file) throws IOException {
		return JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
	}
}
