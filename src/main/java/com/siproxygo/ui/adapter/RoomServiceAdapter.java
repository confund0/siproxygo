package com.siproxygo.ui.adapter;

import android.content.Context;
import android.widget.ArrayAdapter;
import android.widget.Filter;
import androidx.annotation.NonNull;
import com.siproxygo.ui.util.RoomServiceSuggestions;
import java.util.ArrayList;
import java.util.List;

public class RoomServiceAdapter extends ArrayAdapter<String> {

    private List<String> services = List.of();

    private final Filter filter =
            new Filter() {
                @Override
                protected FilterResults performFiltering(final CharSequence constraint) {
                    final List<String> suggestions =
                            RoomServiceSuggestions.suggest(
                                    constraint == null ? "" : constraint.toString(), services);
                    final FilterResults results = new FilterResults();
                    results.values = suggestions;
                    results.count = suggestions.size();
                    return results;
                }

                @Override
                @SuppressWarnings("unchecked")
                protected void publishResults(
                        final CharSequence constraint, final FilterResults results) {
                    clear();
                    if (results.values instanceof List<?> suggestions) {
                        addAll((List<String>) suggestions);
                    }
                    notifyDataSetChanged();
                }
            };

    public RoomServiceAdapter(final Context context, final int viewResourceId) {
        super(context, viewResourceId, new ArrayList<>());
    }

    public void setServices(final List<String> services) {
        this.services = services;
    }

    @Override
    @NonNull
    public Filter getFilter() {
        return filter;
    }
}
