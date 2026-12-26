package com.manvajar.lostinthecloudalram.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.data.GroupEntity;
import com.manvajar.lostinthecloudalram.data.MemberEntity;
import com.manvajar.lostinthecloudalram.databinding.FragmentGroupBinding;
import com.manvajar.lostinthecloudalram.service.TetherService;

import java.util.List;

/**
 * Group management screen: Create group, Show QR, Scan QR, manual code join, saved member roster
 * with Rename, Leave group, duplicate-ID collision Auto-fix, and quick-test fallback selector.
 */
public class GroupFragment extends Fragment implements TetherHost.SnapshotObserver {

    private FragmentGroupBinding binding;
    private TetherHost host;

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
        binding = FragmentGroupBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.btnCreateGroup.setOnClickListener(v -> host.openCreateGroupDialog());
        binding.btnShowQr.setOnClickListener(v -> host.openShowQrDialog());
        binding.btnScanQr.setOnClickListener(v -> host.openScanQr());
        binding.btnEnterCode.setOnClickListener(v -> host.openManualJoinDialog());
        binding.btnRenameMember.setOnClickListener(v -> host.openRenameMemberDialog());
        binding.btnLeaveGroup.setOnClickListener(v -> host.openLeaveGroupDialog());
        binding.btnAutoFixId.setOnClickListener(v -> host.autoFixDuplicateMemberId());

        applyQuickMemberToggle(host.getQuickTestMemberId());
        binding.toggleMemberId.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            host.setQuickTestMemberId(memberIdForButton(checkedId));
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        host.registerSnapshotObserver(this);
        renderGroupState();
        onSnapshotUpdated(host.getLatestSnapshot());
    }

    @Override
    public void onStop() {
        host.unregisterSnapshotObserver(this);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    public void renderGroupState() {
        if (binding == null) {
            return;
        }
        GroupEntity group = host.getActiveGroup();
        if (group == null) {
            binding.textGroupName.setText(R.string.group_none_title);
            binding.textGroupMeta.setText(R.string.group_none_body);
            binding.btnShowQr.setEnabled(false);
            binding.cardQuickTestId.setVisibility(View.VISIBLE);
            binding.cardRoster.setVisibility(View.GONE);
            return;
        }

        binding.textGroupName.setText(group.groupName);
        binding.textGroupMeta.setText(getString(
                R.string.group_meta_fmt,
                PacketCodec.formatGroupCode(group.groupId),
                group.selfMemberId));
        binding.btnShowQr.setEnabled(true);
        binding.cardQuickTestId.setVisibility(View.GONE);
        binding.cardRoster.setVisibility(View.VISIBLE);

        host.getGroupRepository().getMembersForGroup(group.groupId, this::renderRoster);
    }

    private void renderRoster(List<MemberEntity> members) {
        if (binding == null) {
            return;
        }
        binding.layoutSavedMembers.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        int dividerHeight = Math.max(1, Math.round(getResources().getDisplayMetrics().density));
        int dividerColor = androidx.core.content.ContextCompat.getColor(
                requireContext(), R.color.divider_hairline);
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) {
                View divider = new View(requireContext());
                divider.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dividerHeight));
                divider.setBackgroundColor(dividerColor);
                binding.layoutSavedMembers.addView(divider);
            }
            MemberEntity member = members.get(i);
            View row = inflater.inflate(R.layout.item_saved_member, binding.layoutSavedMembers, false);
            TextView name = row.findViewById(R.id.textSavedName);
            TextView meta = row.findViewById(R.id.textSavedMeta);
            name.setText(member.displayName);
            meta.setText(member.isSelf
                    ? "#" + member.memberId + " · You"
                    : "#" + member.memberId + " · " + member.lastState);
            binding.layoutSavedMembers.addView(row);
        }
    }

    @Override
    public void onSnapshotUpdated(@Nullable TetherService.ServiceSnapshot snapshot) {
        if (binding == null) {
            return;
        }
        boolean dup = snapshot != null && snapshot.duplicateSelfIdDetected;
        binding.bannerDupId.setVisibility(dup ? View.VISIBLE : View.GONE);
    }

    private void applyQuickMemberToggle(int id) {
        int btn = R.id.btnMember1;
        if (id == 2) {
            btn = R.id.btnMember2;
        } else if (id == 3) {
            btn = R.id.btnMember3;
        } else if (id == 4) {
            btn = R.id.btnMember4;
        }
        binding.toggleMemberId.check(btn);
    }

    private int memberIdForButton(int id) {
        if (id == R.id.btnMember2) {
            return 2;
        }
        if (id == R.id.btnMember3) {
            return 3;
        }
        if (id == R.id.btnMember4) {
            return 4;
        }
        return 1;
    }
}
