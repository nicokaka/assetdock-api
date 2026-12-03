package com.assetdock.api.common.query;

public final class SearchSqlUtils {

	private SearchSqlUtils() {
	}

	public static String escapeLike(String raw) {
		if (raw == null || raw.isEmpty()) {
			return "";
		}
		return raw
			.replace("\\", "\\\\")
			.replace("%", "\\%")
			.replace("_", "\\_");
	}

	public static String toContainsPattern(String raw) {
		if (raw == null) {
			return "%%";
		}
		return "%" + escapeLike(raw.trim()) + "%";
	}

	public static String toPrefixPattern(String raw) {
		if (raw == null) {
			return "%";
		}
		return escapeLike(raw.trim()) + "%";
	}
}
