package com.manvajar.lostinthecloudalram.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.chip.Chip;
import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.MemberState;
import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.databinding.FragmentFinderBinding;
import com.manvajar.lostinthecloudalram.service.TetherService;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Hot & Cold Finder screen featuring the optical {@link com.manvajar.lostinthecloudalram.ui.view.SignalDialView}.
 * Requests {@code SCAN_MODE_LOW_LATENCY} while visible (cooldown-guarded by TetherService) and
 * returns to {@code SCAN_MODE_BALANCED} on exit.
 */
public class FinderFragment extends Fragment implements TetherHost.SnapshotObserver {

    private FragmentFinderBinding binding;
    private TetherHost host;
    private final Set<Integer> renderedChipIds = new HashSet<>();

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        host = (TetherHost) context;
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        binding = FragmentFinderBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        host.registerSnapshotObserver(this);
        TetherService svc = host.getTetherService();
        if (svc != null) {
            svc.setFinderModeEnabled(true);
        }
        onSnapshotUpdated(host.getLatestSnapshot());
    }

    @Override
    public void onStop() {
        TetherService svc = host.getTetherService();
        if (svc != null) {
            svc.setFinderModeEnabled(false);
        }
        host.unregisterSnapshotObserver(this);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        renderedChipIds.clear();
        binding = null;
        super.onDestroyView();
    }

    @Override
    public void onSnapshotUpdated(@Nullable TetherService.ServiceSnapshot snapshot) {
        if (binding == null) {
            return;
        }
        if (snapshot == null || snapshot.memberStatuses.isEmpty()) {
            binding.signalDial.updateSignal(
                    null,
                    Double.NaN,
                    0.0,
                    getString(R.string.finder_dial_idle),
                    getString(R.string.finder_dial_waiting));
            binding.cardFinderInfo.setVisibility(View.GONE);
            binding.textFinderEmpty.setVisibility(View.VISIBLE);
            binding.chipGroupMembers.removeAllViews();
            renderedChipIds.clear();
            return;
        }

        binding.cardFinderInfo.setVisibility(View.VISIBLE);
        binding.textFinderEmpty.setVisibility(View.GONE);

        Map<Integer, String> labels =
                snapshot.memberLabels != null ? snapshot.memberLabels : Collections.emptyMap();
        syncMemberChips(snapshot.memberStatuses, labels);

        int selectedId = host.getSelectedFinderMemberId();
        MemberStatus target = findMember(snapshot.memberStatuses, selectedId);
        if (target == null) {
            target = snapshot.memberStatuses.get(0);
            host.setSelectedFinderMemberId(target.getMemberId());
        }

        String label = formatName(target.getMemberId(), labels);
        binding.textFinderSelected.setText(label);
        binding.textFinderMeta.setText(getString(
                R.string.finder_meta_fmt,
                target.getFilteredRssiDbm(),
                target.getRawRssiDbm(),
                target.getAgeSeconds(snapshot.nowElapsedMs)));
        binding.textFinderScanMode.setText(
                snapshot.finderLowLatencyActive
                        ? R.string.finder_mode_fast
                        : R.string.finder_mode_balanced);

        String title;
        String subtitle;
        if (target.getState() == MemberState.LOST) {
            title = getString(R.string.state_lost);
            subtitle = getString(R.string.finder_dial_lost_sub);
        } else {
            title = target.getState() == MemberState.NEAR
                    ? getString(R.string.state_near)
                    : getString(R.string.state_far);
            if (target.getTrendDbm() > 1.5) {
                subtitle = getString(R.string.finder_trend_warmer);
            } else if (target.getTrendDbm() < -1.5) {
                subtitle = getString(R.string.finder_trend_cooler);
            } else {
                subtitle = getString(R.string.finder_trend_steady);
            }
        }
        binding.signalDial.updateSignal(
                target.getState(),
                target.getFilteredRssiDbm(),
                target.getTrendDbm(),
                title,
                subtitle);
    }

    private void syncMemberChips(List<MemberStatus> statuses, Map<Integer, String> labels) {
        Set<Integer> nextIds = new HashSet<>();
        for (MemberStatus s : statuses) {
            nextIds.add(s.getMemberId());
        }
        if (nextIds.equals(renderedChipIds)) {
            return;
        }
        renderedChipIds.clear();
        renderedChipIds.addAll(nextIds);
        binding.chipGroupMembers.removeAllViews();

        int selected = host.getSelectedFinderMemberId();
        for (MemberStatus s : statuses) {
            Chip chip = new Chip(requireContext());
            chip.setText(formatName(s.getMemberId(), labels));
            chip.setCheckable(true);
            chip.setChecked(s.getMemberId() == selected);
            chip.setChipBackgroundColorResource(R.color.segment_bg_tint);
            chip.setTextColor(androidx.core.content.ContextCompat.getColorStateList(
                    requireContext(), R.color.segment_text_tint));
            chip.setChipStrokeWidth(0f);
            chip.setCheckedIconVisible(false);
            chip.setChipCornerRadius(24f * getResources().getDisplayMetrics().density);
            chip.setOnClickListener(v -> {
                host.setSelectedFinderMemberId(s.getMemberId());
                onSnapshotUpdated(host.getLatestSnapshot());
            });
            binding.chipGroupMembers.addView(chip);
        }
    }

    @Nullable
    private static MemberStatus findMember(List<MemberStatus> list, int memberId) {
        for (MemberStatus s : list) {
            if (s.getMemberId() == memberId) {
                return s;
            }
        }
        return null;
    }

    private String formatName(int memberId, Map<Integer, String> labels) {
        String custom = labels.get(memberId);
        if (custom != null && !custom.isEmpty() && !custom.startsWith("Member #")) {
            return getString(R.string.member_with_id, custom, memberId);
        }
        return getString(R.string.member_numbered, memberId);
    }
}
