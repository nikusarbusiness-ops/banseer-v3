package de.serverbanmarker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.session.Session;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Merkt sich pro Minecraft-Account, auf welchen Servern man gebannt ist.
 * Gespeichert in config/serverbanmarker-accounts.json.
 */
public final class BanTracker {
	public static final class BanRecord {
		/** Ablaufzeit in ms (Unix), -1 = permanent */
		public long expiresAt = -1;
		/** true, wenn der Server keine auslesbare Dauer geliefert hat */
		public boolean unknownDuration = false;
		public boolean ipBan = false;
		public String reason;
		public String serverName;
	}

	public static final class Account {
		public String name;
		public Map<String, BanRecord> bans = new LinkedHashMap<>();
	}

	private static final class Root {
		Map<String, Account> accounts = new LinkedHashMap<>();
	}

	private static final Logger LOG = LoggerFactory.getLogger("ServerBanMarker");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, Account> ACCOUNTS = new LinkedHashMap<>();
	private static final String VANILLA_PREFIX = "multiplayer.disconnect.banned";

	private static final Pattern ABS_DATE = Pattern.compile(
			"(\\d{4})-(\\d{2})-(\\d{2})\\D{1,6}?(\\d{2}):(\\d{2}):(\\d{2})(?:\\s*([+-]\\d{4}))?");
	private static final Pattern BAN_WORD = Pattern.compile(
			"(?i)(\\bban(s|ned|ning)?\\b|blacklist|suspended|gebannt|\\bbann|gesperrt|\\bbanni|baneado|\\u0437\\u0430\\u0431\\u0430\\u043d|\\u0431\\u0430\\u043d)");
	private static final Pattern PERMANENT = Pattern.compile(
			"(?i)(\\bperm(anent(ly)?|a)?\\b|dauerhaft|unbefristet|lifetime|forever|f\\u00fcr immer|for life)");
	private static final Pattern REL = Pattern.compile(
			"(\\d+)\\s*(years?|yrs?|months?|mos?|weeks?|wks?|days?|hours?|hrs?|minutes?|mins?|seconds?|secs?"
					+ "|jahre?n?|monate?n?|wochen?|tage?n?|stunden?|std|minuten?|sekunden?|[ywdhms])(?![a-zA-Z])",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern GAP = Pattern.compile("^[\\s,&]*(and|und)?[\\s,&]*$", Pattern.CASE_INSENSITIVE);
	private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

	// Zustand
	private static String lastAddress = null;
	private static String lastName = null;
	private static String joinedAddress = null;
	private static long joinedAt = 0;

	private BanTracker() {}

	// ---------- Account ----------

	private static String accountKey() {
		try {
			Session s = MinecraftClient.getInstance().getSession();
			UUID id = s.getUuidOrNull();
			if (id != null) return id.toString();
			return "name:" + s.getUsername().toLowerCase(Locale.ROOT);
		} catch (Throwable t) {
			return "unknown";
		}
	}

	public static String currentAccountName() {
		try {
			return MinecraftClient.getInstance().getSession().getUsername();
		} catch (Throwable t) {
			return "?";
		}
	}

	/** Bann-Liste des aktuell eingeloggten Accounts. */
	private static Map<String, BanRecord> bans() {
		Account a = ACCOUNTS.computeIfAbsent(accountKey(), k -> new Account());
		a.name = currentAccountName();
		if (a.bans == null) a.bans = new LinkedHashMap<>();
		return a.bans;
	}

	// ---------- Datei ----------

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("serverbanmarker-accounts.json");
	}

	private static Path oldFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("serverbanmarker.json");
	}

	public static String key(String address) {
		if (address == null) return "";
		String k = address.trim().toLowerCase(Locale.ROOT);
		if (k.endsWith(":25565")) k = k.substring(0, k.length() - 6);
		return k;
	}

	public static synchronized void load() {
		try {
			Path f = file();
			if (Files.exists(f)) {
				Root root = GSON.fromJson(Files.readString(f), Root.class);
				if (root != null && root.accounts != null) ACCOUNTS.putAll(root.accounts);
			} else if (Files.exists(oldFile())) {
				// Migration der alten Datei (Version 1.0/1.1) auf den aktuellen Account
				Map<String, BanRecord> old = GSON.fromJson(Files.readString(oldFile()),
						new TypeToken<Map<String, BanRecord>>() {}.getType());
				if (old != null) {
					old.forEach((k, v) -> bans().put(key(k), v));
					save();
				}
			}
		} catch (Exception e) {
			LOG.error("Konnte Datei nicht laden", e);
		}
	}

	private static synchronized void save() {
		try {
			Root root = new Root();
			ACCOUNTS.forEach((k, v) -> {
				if (v.bans != null && !v.bans.isEmpty()) root.accounts.put(k, v);
			});
			Files.writeString(file(), GSON.toJson(root));
		} catch (IOException e) {
			LOG.error("Konnte Datei nicht speichern", e);
		}
	}

	// ---------- Verbindungs-Zustand ----------

	public static synchronized void setLastServer(String address, String name) {
		lastAddress = address;
		lastName = name;
	}

	public static synchronized void onJoined(String address, String name) {
		lastAddress = address;
		lastName = name;
		joinedAddress = address;
		joinedAt = System.currentTimeMillis();
	}

	public static synchronized void onLeftServer() {
		joinedAddress = null;
	}

	/** Pro Client-Tick: nach 5 Sekunden auf dem Server gilt der Bann als aufgehoben. */
	public static synchronized void tick() {
		String a = joinedAddress;
		if (a != null && System.currentTimeMillis() - joinedAt > 5000) {
			joinedAddress = null;
			if (bans().remove(key(a)) != null) {
				LOG.info("Bann-Markierung fuer {} entfernt (erfolgreich beigetreten)", a);
				save();
			}
		}
	}

	// ---------- Bann erkennen ----------

	/** Wird vom DisconnectedScreen aufgerufen. */
	public static synchronized void onDisconnect(Text reasonText) {
		String address = lastAddress;
		String serverName = lastName;
		lastAddress = null;
		lastName = null;
		if (reasonText == null) return;

		String full = reasonText.getString();
		LOG.info("Disconnect von '{}': {}", address, full.replace('\n', ' '));
		if (address == null) return;

		List<TranslatableTextContent> parts = new ArrayList<>();
		collect(reasonText, parts);

		boolean vanilla = false;
		boolean ip = false;
		boolean vanillaExpiration = false;
		String reason = null;
		for (TranslatableTextContent tc : parts) {
			String k = tc.getKey();
			if (k.startsWith(VANILLA_PREFIX)) {
				vanilla = true;
				if (k.contains("banned_ip")) ip = true;
				if (k.endsWith(".expiration")) vanillaExpiration = true;
				if (k.endsWith(".reason") && tc.getArgs().length > 0) {
					Object a = tc.getArgs()[0];
					reason = a instanceof Text t ? t.getString() : String.valueOf(a);
				}
			}
		}

		if (!vanilla && !BAN_WORD.matcher(full).find()) return; // kein Bann

		BanRecord r = new BanRecord();
		r.ipBan = ip;
		r.reason = reason;
		r.serverName = serverName;

		long abs = parseAbsolute(full);
		long rel = parseRelative(full);
		if (abs > 0) {
			r.expiresAt = abs;
		} else if (vanilla && !vanillaExpiration) {
			r.expiresAt = -1; // Vanilla ohne Ablaufdatum = permanent
		} else if (PERMANENT.matcher(full).find()) {
			r.expiresAt = -1;
		} else if (rel > 0) {
			r.expiresAt = System.currentTimeMillis() + rel;
		} else {
			r.unknownDuration = true;
		}

		bans().put(key(address), r);
		LOG.info("Bann fuer '{}' (Account {}) gespeichert: {}", address, currentAccountName(),
				describe(r).replace('\n', ' '));
		save();
	}

	/** Liefert den aktiven Bann fuer die Adresse (aktueller Account) oder null. */
	public static synchronized BanRecord get(String address) {
		Map<String, BanRecord> b = bans();
		String k = key(address);
		BanRecord r = b.get(k);
		if (r == null) return null;
		if (r.expiresAt > 0 && r.expiresAt <= System.currentTimeMillis()) {
			b.remove(k);
			save();
			return null;
		}
		return r;
	}

	/** Alle aktiven Banns des aktuellen Accounts, sortiert nach Ablauf (permanente zuletzt). */
	public static synchronized List<Map.Entry<String, BanRecord>> list() {
		Map<String, BanRecord> b = bans();
		long now = System.currentTimeMillis();
		boolean changed = b.values().removeIf(r -> r.expiresAt > 0 && r.expiresAt <= now);
		if (changed) save();
		List<Map.Entry<String, BanRecord>> out = new ArrayList<>();
		b.forEach((k, v) -> out.add(new AbstractMap.SimpleEntry<>(k, v)));
		out.sort(Comparator.comparingLong(e -> e.getValue().expiresAt > 0 ? e.getValue().expiresAt : Long.MAX_VALUE));
		return out;
	}

	public static synchronized void clearCurrent() {
		bans().clear();
		save();
	}

	// ---------- Anzeige ----------

	public static String remainingText(BanRecord r) {
		if (r.expiresAt > 0) return "noch " + formatDuration(r.expiresAt - System.currentTimeMillis());
		if (r.unknownDuration) return "Dauer unbekannt";
		return "PERMANENT";
	}

	public static String untilText(BanRecord r) {
		if (r.expiresAt <= 0) return "";
		return "bis " + LocalDateTime.ofInstant(Instant.ofEpochMilli(r.expiresAt), ZoneId.systemDefault())
				.format(SHOWN);
	}

	/** Zweizeiliger Text fuer die Serverliste (ersetzt die MOTD). */
	public static String describe(BanRecord r) {
		String what = r.ipBan ? "IP-Bann" : "Gebannt";
		String line1 = what + " - " + remainingText(r);

		String extra = r.reason != null && !r.reason.isBlank() ? oneLine(r.reason) : "";
		String until = untilText(r);
		String line2;
		if (!until.isEmpty()) {
			line2 = until + (extra.isEmpty() ? "" : " | " + extra);
		} else {
			line2 = extra.isEmpty() ? "" : "Grund: " + extra;
		}
		return line2.isEmpty() ? line1 : line1 + "\n" + line2;
	}

	private static String oneLine(String s) {
		return s.replace('\n', ' ').trim();
	}

	private static String formatDuration(long ms) {
		long s = Math.max(0, ms / 1000);
		long d = s / 86400;
		long h = (s % 86400) / 3600;
		long m = (s % 3600) / 60;
		long sec = s % 60;
		if (d > 0) return d + (d == 1 ? " Tag " : " Tage ") + h + " Std";
		if (h > 0) return h + " Std " + m + " Min";
		return m + " Min " + sec + " Sek";
	}

	// ---------- Parsen ----------

	private static void collect(Text t, List<TranslatableTextContent> out) {
		if (t.getContent() instanceof TranslatableTextContent tc) {
			out.add(tc);
			for (Object a : tc.getArgs()) {
				if (a instanceof Text at) collect(at, out);
			}
		}
		for (Text s : t.getSiblings()) collect(s, out);
	}

	private static long parseAbsolute(String text) {
		Matcher m = ABS_DATE.matcher(text);
		if (!m.find()) return -1;
		try {
			ZoneId zone = ZoneId.systemDefault();
			if (m.group(7) != null) {
				String o = m.group(7);
				int sign = o.charAt(0) == '-' ? -1 : 1;
				zone = ZoneOffset.ofHoursMinutes(sign * Integer.parseInt(o.substring(1, 3)),
						sign * Integer.parseInt(o.substring(3, 5)));
			}
			LocalDateTime ldt = LocalDateTime.of(
					Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
					Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
			return ldt.atZone(zone).toInstant().toEpochMilli();
		} catch (DateTimeException | NumberFormatException e) {
			return -1;
		}
	}

	/** Erkennt Angaben wie "6d 23h 59m", "3 days, 4 hours" oder "2 Tage 5 Stunden". Liefert Millisekunden oder -1. */
	private static long parseRelative(String text) {
		Matcher m = REL.matcher(text);
		long total = 0;
		int prevEnd = -1;
		boolean any = false;
		while (m.find()) {
			if (any && !GAP.matcher(text.substring(prevEnd, m.start())).matches()) break;
			try {
				total += Long.parseLong(m.group(1)) * unitMs(m.group(2).toLowerCase(Locale.ROOT));
			} catch (NumberFormatException e) {
				return -1;
			}
			any = true;
			prevEnd = m.end();
		}
		return any && total > 0 ? total : -1;
	}

	private static long unitMs(String u) {
		final long SEC = 1000L, MIN = 60 * SEC, HOUR = 60 * MIN, DAY = 24 * HOUR;
		if (u.startsWith("mo")) return 30 * DAY;
		if (u.startsWith("mi") || u.equals("m")) return MIN;
		if (u.startsWith("y") || u.startsWith("j")) return 365 * DAY;
		if (u.startsWith("w")) return 7 * DAY;
		if (u.startsWith("d") || u.startsWith("t")) return DAY;
		if (u.startsWith("h") || u.startsWith("st")) return HOUR;
		return SEC;
	}
}
