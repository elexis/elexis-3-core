package ch.elexis.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import ch.elexis.core.preferences.ConfigJsonUtil;

public class Test_ConfigJsonUtil {

	private static Map<String, String> entries(String... keyValues) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (int i = 0; i < keyValues.length; i += 2) {
			ret.put(keyValues[i], keyValues[i + 1]);
		}
		return ret;
	}

	@Test
	public void testExportEnvelopeFormat() {
		Map<String, String> entries = entries("agenda/farben/typ/Normal", "3a87ad", "agenda/show_reason", "1");
		JsonObject root = ConfigJsonUtil.toJsonTree(entries, 1730000000000L, "contact-1");

		assertEquals(1730000000000L, root.get(ConfigJsonUtil.KEY_LAST_MODIFICATION_RAW).getAsLong());
		assertTrue(root.has(ConfigJsonUtil.KEY_LAST_MODIFICATION));
		assertEquals("contact-1", root.get(ConfigJsonUtil.KEY_USER_CONTACT_ID).getAsString());

		JsonObject entriesObject = root.get(ConfigJsonUtil.KEY_ENTRIES).getAsJsonObject();
		assertEquals("3a87ad",
				entriesObject.get("agenda").getAsJsonObject().get("farben").getAsJsonObject().get("typ")
						.getAsJsonObject().get("Normal").getAsString());
		assertEquals("1", entriesObject.get("agenda").getAsJsonObject().get("show_reason").getAsString());

		// pretty printed string contains the envelope
		String json = ConfigJsonUtil.toJsonString(entries, null, null);
		assertTrue(json.contains("\"entries\""));
		assertFalse(JsonParser.parseString(json).getAsJsonObject().has(ConfigJsonUtil.KEY_USER_CONTACT_ID));
	}

	@Test
	public void testRoundTrip() {
		Map<String, String> entries = entries("agenda/farben/typ/Normal", "3a87ad", "agenda/farben/status/-", "ffffff",
				"reminder/colors/OPEN", "00FF00", "simple", "x");
		JsonObject root = ConfigJsonUtil.toJsonTree(entries, 1730000000000L, null);
		assertEquals(entries, ConfigJsonUtil.flatten(root));
	}

	@Test
	public void testFlattenFlatAndNestedJson() {
		assertEquals(entries("a/b", "1", "c", "2"), ConfigJsonUtil.parseConfigJson("{\"a/b\":\"1\",\"c\":\"2\"}"));
		assertEquals(entries("a/b", "1", "c", "2"),
				ConfigJsonUtil.parseConfigJson("{\"a\":{\"b\":\"1\"},\"c\":\"2\"}"));
	}

	@Test
	public void testFlattenSkipsMetadataKeys() {
		String json = "{\"last-modification-raw\":123,\"last-modification\":\"2024-10-27T10:00:00\","
				+ "\"user-contact-id\":\"c1\",\"dry-run\":true,\"real/key\":\"v\"}";
		assertEquals(entries("real/key", "v"), ConfigJsonUtil.parseConfigJson(json));
	}

	@Test
	public void testFlattenJsonNullIsDelete() {
		Map<String, String> flat = ConfigJsonUtil.parseConfigJson("{\"entries\":{\"a/b\":null,\"c\":\"2\"}}");
		assertEquals(2, flat.size());
		assertTrue(flat.containsKey("a/b"));
		assertNull(flat.get("a/b"));
		assertEquals("2", flat.get("c"));
	}

	@Test
	public void testDiff() {
		Map<String, String> current = entries("a", "1", "b", "2", "d", "x");
		Map<String, String> incoming = entries("a", "1", "b", "3", "c", "4", "d", null);
		Map<String, String> changes = ConfigJsonUtil.diff(current, incoming);

		assertEquals(3, changes.size());
		assertFalse(changes.containsKey("a"));
		assertEquals("2 => 3", changes.get("b"));
		assertEquals("new: 4", changes.get("c"));
		assertEquals("x => null", changes.get("d"));
	}

	@Test
	public void testParseWhitelist() {
		String content = "# comment\n\nagenda/farben/\n  reminder/colors/CLOSED  \n\n#another\nagenda/show_reason\n";
		List<String> whitelist = ConfigJsonUtil.parseWhitelist(content);
		assertEquals(List.of("agenda/farben/", "reminder/colors/CLOSED", "agenda/show_reason"), whitelist);
		assertTrue(ConfigJsonUtil.parseWhitelist(null).isEmpty());
	}

	@Test
	public void testMatchesWhitelist() {
		List<String> whitelist = List.of("agenda/farben/", "agenda/show_reason");
		assertTrue(ConfigJsonUtil.matchesWhitelist("agenda/farben/typ/Normal", whitelist));
		assertTrue(ConfigJsonUtil.matchesWhitelist("agenda/show_reason", whitelist));
		assertFalse(ConfigJsonUtil.matchesWhitelist("agenda/show_reason_default", whitelist));
		assertFalse(ConfigJsonUtil.matchesWhitelist("reminder/colors/OPEN", whitelist));
		// empty whitelist matches everything
		assertTrue(ConfigJsonUtil.matchesWhitelist("anything", List.of()));
		assertTrue(ConfigJsonUtil.matchesWhitelist("anything", null));
	}

	@Test
	public void testApplyWhitelist() {
		Map<String, String> entries = entries("agenda/farben/typ/Normal", "3a87ad", "agenda/show_reason", "1",
				"reminder/colors/OPEN", "00FF00");
		Map<String, String> filtered = ConfigJsonUtil.applyWhitelist(entries, List.of("agenda/"));
		assertEquals(entries("agenda/farben/typ/Normal", "3a87ad", "agenda/show_reason", "1"), filtered);
		// no whitelist returns entries unchanged
		assertEquals(entries, ConfigJsonUtil.applyWhitelist(entries, null));
	}

	@Test
	public void testLoadWhitelistFromFile() throws Exception {
		File file = File.createTempFile("whitelist", ".txt");
		file.deleteOnExit();
		Files.writeString(file.toPath(), "# comment\nagenda/farben/\nreminder/colors/CLOSED\n",
				StandardCharsets.UTF_8);
		assertEquals(List.of("agenda/farben/", "reminder/colors/CLOSED"), ConfigJsonUtil.loadWhitelist(file));
	}

	@Test
	public void testWriteAndReadJsonFile() throws Exception {
		File file = File.createTempFile("config", ".json");
		file.deleteOnExit();
		Map<String, String> entries = entries("a/b", "1");
		ConfigJsonUtil.writeJsonToFile(ConfigJsonUtil.toJsonTree(entries, null, "c1"), file);
		assertEquals(entries, ConfigJsonUtil.flatten(ConfigJsonUtil.readJsonFromFile(file)));
	}
}
