package com.siproxygo.ui.util;

import com.google.common.collect.ImmutableMap;

import java.util.Map;

public final class UriHelper {
	public static Map<String, String> parseQueryString(final String q) {
		if (q == null || q.isEmpty()) {
            return ImmutableMap.of();
		}
		final ImmutableMap.Builder<String,String> queryMapBuilder = new ImmutableMap.Builder<>();

		final String[] query = q.split("&");
		for (final String param : query) {
			final String[] pair = param.split("=");
			queryMapBuilder.put(pair[0], pair.length == 2 && !pair[1].isEmpty() ? pair[1] : null);
		}

		return queryMapBuilder.build();
	}
}