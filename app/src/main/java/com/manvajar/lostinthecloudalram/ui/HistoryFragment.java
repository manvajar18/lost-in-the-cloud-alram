package com.manvajar.lostinthecloudalram.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.data.SightingEntity;
import com.manvajar.lostinthecloudalram.databinding.FragmentHistoryBinding;
import com.manvajar.lostinthecloudalram.ui.adapter.HistoryListAdapter;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Sighting & SOS history screen backed by Room SQLite with offline {@code geo:} map pins.
 */
public class HistoryFragment extends Fragment {

    private FragmentHistoryBinding binding;
    private TetherHost host;
    private HistoryListAdapter adapter;
    private SightingEntity latestGpsRow;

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
        binding = FragmentHistoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        adapter = new HistoryListAdapter(row -> host.openSightingInMaps(row));
        binding.recyclerHistory.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.recyclerHistory.setAdapter(adapter);
        binding.btnOpenLastGps.setOnClickListener(v -> {
            if (latestGpsRow != null) {
                host.openSightingInMaps(latestGpsRow);
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshHistory();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    public void refreshHistory() {
        if (binding == null) {
            return;
        }
        int groupId = host.getCurrentGroupId();
        host.getGroupRepository().getMemberLabelsMap(groupId, labels ->
                host.getGroupRepository().getRecentSightings(groupId, 100, rows -> {
                    if (binding == null) {
                        return;
                    }
                    Map<Integer, String> safeLabels = labels != null ? labels : Collections.emptyMap();
                    List<SightingEntity> safeRows = rows != null ? rows : Collections.emptyList();
                    adapter.submitData(safeRows, safeLabels);
                    binding.textHistoryCount.setText(getResources().getQuantityString(
                            R.plurals.history_count_plurals, safeRows.size(), safeRows.size()));
                    boolean isEmpty = safeRows.isEmpty();
                    binding.recyclerHistory.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
                    binding.emptyHistory.setVisibility(isEmpty ? View.VISIBLE : View.GONE);

                    latestGpsRow = null;
                    for (SightingEntity row : safeRows) {
                        if (row.latitude != null && row.longitude != null) {
                            latestGpsRow = row;
                            break;
                        }
                    }
                    binding.btnOpenLastGps.setEnabled(latestGpsRow != null);
                    binding.btnOpenLastGps.setAlpha(latestGpsRow != null ? 1f : 0.45f);
                }));
    }
}
