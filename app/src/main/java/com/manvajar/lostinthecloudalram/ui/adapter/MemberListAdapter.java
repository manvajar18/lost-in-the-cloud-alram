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

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.MemberState;
import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.ui.view.SignalBarsView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Clean RecyclerView adapter rendering each live group member card with status dot, qualitative
 * 4-bar meter, tabular age, and optional SOS badge (no metres shown).
 */
public class MemberListAdapter extends RecyclerView.Adapter<MemberListAdapter.Holder> {

    public interface OnMemberClickListener {
        void onMemberClicked(int memberId);
    }

    private final List<MemberStatus> items = new ArrayList<>();
    private Map<Integer, String> labels = Collections.emptyMap();
    private long nowElapsedMs;
    private final OnMemberClickListener clickListener;

    public MemberListAdapter(OnMemberClickListener clickListener) {
        this.clickListener = clickListener;
    }

    public void submitData(
            List<MemberStatus> statuses,
            Map<Integer, String> memberLabels,
            long nowElapsedMs) {
        items.clear();
        if (statuses != null) {
            items.addAll(statuses);
        }
        this.labels = memberLabels != null ? memberLabels : Collections.emptyMap();
        this.nowElapsedMs = nowElapsedMs;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_member, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        MemberStatus status = items.get(position);
        Context ctx = holder.itemView.getContext();

        String custom = labels.get(status.getMemberId());
        String displayName = (custom != null && !custom.isEmpty() && !custom.startsWith("Member #"))
                ? ctx.getString(R.string.member_with_id, custom, status.getMemberId())
                : ctx.getString(R.string.member_numbered, status.getMemberId());
        holder.name.setText(displayName);

        int stateColor;
        String stateWord;
        if (status.getState() == MemberState.NEAR) {
            stateColor = ContextCompat.getColor(ctx, R.color.state_near);
            stateWord = ctx.getString(R.string.state_near);
        } else if (status.getState() == MemberState.FAR) {
            stateColor = ContextCompat.getColor(ctx, R.color.state_far);
            stateWord = ctx.getString(R.string.state_far);
        } else {
            stateColor = ContextCompat.getColor(ctx, R.color.state_lost);
            stateWord = ctx.getString(R.string.state_lost);
        }

        holder.dot.setBackgroundTintList(ColorStateList.valueOf(stateColor));
        holder.meta.setText(ctx.getString(
                R.string.member_meta_fmt,
                stateWord,
                ctx.getString(R.string.age_seconds, status.getAgeSeconds(nowElapsedMs))));
        holder.sosTag.setVisibility(status.isSos() ? View.VISIBLE : View.GONE);
        holder.bars.setSignal(status.getState(), status.getFilteredRssiDbm());

        holder.itemView.setOnClickListener(v -> {
            if (clickListener != null) {
                clickListener.onMemberClicked(status.getMemberId());
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final View dot;
        final TextView name;
        final TextView meta;
        final TextView sosTag;
        final SignalBarsView bars;

        Holder(@NonNull View itemView) {
            super(itemView);
            dot = itemView.findViewById(R.id.dotState);
            name = itemView.findViewById(R.id.textMemberName);
            meta = itemView.findViewById(R.id.textMemberMeta);
            sosTag = itemView.findViewById(R.id.tagSos);
            bars = itemView.findViewById(R.id.signalBars);
        }
    }
}
