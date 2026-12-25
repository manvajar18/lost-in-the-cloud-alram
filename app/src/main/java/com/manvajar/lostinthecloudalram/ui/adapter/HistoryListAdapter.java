package com.manvajar.lostinthecloudalram.ui.adapter;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.data.SightingEntity;
import com.manvajar.lostinthecloudalram.location.LocationSnapshot;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * RecyclerView adapter displaying Room {@link SightingEntity} transition and SOS history rows.
 */
public class HistoryListAdapter extends RecyclerView.Adapter<HistoryListAdapter.Holder> {

    public interface OnMapClickListener {
        void onMapClicked(SightingEntity sighting);
    }

    private final List<SightingEntity> items = new ArrayList<>();
    private Map<Integer, String> labels = Collections.emptyMap();
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("dd MMM, HH:mm:ss", Locale.US);
    private final OnMapClickListener mapListener;

    public HistoryListAdapter(OnMapClickListener mapListener) {
        this.mapListener = mapListener;
    }

    public void submitData(List<SightingEntity> rows, Map<Integer, String> memberLabels) {
        items.clear();
        if (rows != null) {
            items.addAll(rows);
        }
        this.labels = memberLabels != null ? memberLabels : Collections.emptyMap();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_history, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        SightingEntity row = items.get(position);
        Context ctx = holder.itemView.getContext();

        String custom = labels.get(row.memberId);
        String who = (custom != null && !custom.isEmpty() && !custom.startsWith("Member #"))
                ? ctx.getString(R.string.member_with_id, custom, row.memberId)
                : ctx.getString(R.string.member_numbered, row.memberId);

        int dotColor;
        String eventText;
        if ("SOS".equals(row.eventType)) {
            dotColor = ContextCompat.getColor(ctx, R.color.state_lost);
            eventText = "SOS_SENT".equals(row.newState)
                    ? ctx.getString(R.string.history_sos_sent)
                    : ctx.getString(R.string.history_sos_received);
        } else {
            eventText = ctx.getString(
                    R.string.history_transition_fmt,
                    row.previousState,
                    row.newState);
            if ("LOST".equals(row.newState)) {
                dotColor = ContextCompat.getColor(ctx, R.color.state_lost);
            } else if ("FAR".equals(row.newState)) {
                dotColor = ContextCompat.getColor(ctx, R.color.state_far);
            } else {
                dotColor = ContextCompat.getColor(ctx, R.color.state_near);
            }
        }

        holder.dot.setBackgroundTintList(ColorStateList.valueOf(dotColor));
        holder.title.setText(ctx.getString(R.string.history_title_fmt, who, eventText));

        String time = timeFormat.format(new Date(row.timestampWallMs));
        boolean hasGps = row.latitude != null && row.longitude != null;
        if (hasGps) {
            LocationSnapshot snap = new LocationSnapshot(
                    row.latitude,
                    row.longitude,
                    row.accuracyMeters != null ? row.accuracyMeters : 0f,
                    row.timestampWallMs,
                    "gps");
            holder.meta.setText(ctx.getString(
                    R.string.history_meta_gps_fmt, time, snap.formatCoordinates()));
            holder.btnMap.setVisibility(View.VISIBLE);
            holder.btnMap.setOnClickListener(v -> {
                if (mapListener != null) {
                    mapListener.onMapClicked(row);
                }
            });
        } else {
            holder.meta.setText(ctx.getString(
                    R.string.history_meta_nogps_fmt, time, ctx.getString(R.string.label_no_gps)));
            holder.btnMap.setVisibility(View.GONE);
            holder.btnMap.setOnClickListener(null);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final View dot;
        final TextView title;
        final TextView meta;
        final MaterialButton btnMap;

        Holder(@NonNull View itemView) {
            super(itemView);
            dot = itemView.findViewById(R.id.dotEvent);
            title = itemView.findViewById(R.id.textEventTitle);
            meta = itemView.findViewById(R.id.textEventMeta);
            btnMap = itemView.findViewById(R.id.btnRowMap);
        }
    }
}
