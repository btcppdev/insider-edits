package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Sorting is local. The original publication_version remains exact for reviews. */
final class DraftList {
    enum Sort {
        MODIFIED("Modified"), CREATED("Created"), AUTHOR("Author");
        final String label;
        Sort(String label) { this.label = label; }
    }

    static final class Item {
        final JSONObject draft;
        final String title, authors;
        final Instant modified, created;

        Item(JSONObject draft) {
            this.draft = draft;
            title = draft.optString("title").trim();
            authors = draft.isNull("authors_label") ? "" : draft.optString("authors_label").trim();
            modified = timestamp(draft.optString("local_modified", draft.optString("publication_version")));
            created = timestamp(draft.optString("created_at"));
        }

        private static Instant timestamp(String value) {
            if (value.isEmpty()) return null;
            try { return OffsetDateTime.parse(value).toInstant(); }
            catch (DateTimeParseException e) { return null; }
        }
    }

    final List<Item> items = new ArrayList<>();
    final Sort sort;
    final boolean ascending;

    DraftList(JSONObject workspace) throws Exception {
        JSONObject order = workspace.optJSONObject("draft_order");
        Sort selected = Sort.MODIFIED;
        if (order != null) {
            for (Sort option : Sort.values())
                if (option.name().equals(order.optString("sort"))) selected = option;
        }
        sort = selected;
        ascending = order != null && order.optBoolean("ascending", sort == Sort.AUTHOR);
        JSONArray entries = workspace.getJSONArray("drafts");
        JSONObject writing = workspace.optJSONObject("writing");
        for (int i = 0; i < entries.length(); i++) {
            JSONObject draft = entries.getJSONObject(i);
            if (writing == null || !writing.has(draft.getString("id"))) items.add(new Item(draft));
        }
        if (writing != null) {
            for (var keys = writing.keys(); keys.hasNext();)
                items.add(new Item(writing.getJSONObject(keys.next().toString())));
        }
        Comparator<Item> by;
        if (sort == Sort.AUTHOR) {
            Comparator<String> names = String.CASE_INSENSITIVE_ORDER;
            by = Comparator.comparing(item -> item.authors.isEmpty() ? null : item.authors,
                    Comparator.nullsLast(ascending ? names : names.reversed()));
        } else {
            Comparator<Instant> times = ascending ? Comparator.naturalOrder() : Comparator.reverseOrder();
            by = Comparator.comparing(item -> sort == Sort.CREATED ? item.created : item.modified,
                    Comparator.nullsLast(times));
        }
        items.sort(by.thenComparing(item -> item.modified, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(item -> item.title, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(item -> item.draft.optString("id")));
    }

    JSONObject orderAfterTap(Sort option) throws Exception {
        return new JSONObject().put("sort", option.name())
                .put("ascending", option == sort ? !ascending : option == Sort.AUTHOR);
    }
}
