package com.manvajar.lostinthecloudalram.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.MemberState;
import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.databinding.FragmentLiveBinding;
import com.manvajar.lostinthecloudalram.service.TetherService;
import com.manvajar.lostinthecloudalram.ui.adapter.MemberListAdapter;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Primary Live screen showing group state counts, active alerts, tracked members, Start/Stop
 * tracking, and the pocket-safe 2-second press-and-hold SOS control.
 */
public class LiveFragment extends Fragment implements TetherHost.SnapshotObserver {

    private static final long SOS_HOLD_DURATION_MS = 2_000L;

    private FragmentLiveBinding binding;
    private TetherHost host;
    private MemberListAdapter adapter;
    private boolean selfSosActive;
    private boolean holdingToTriggerSos;
    private ValueAnimator sosAnimator;
    private final Handler sosHandler = new Handler(Looper.getMainLooper());
    private final Runnable triggerSosRunnable = () -> {
        if (binding == null || selfSosActive) {
            return;
        }
        cancelSosAnimator();
        TetherService svc = host.getTetherService();
        if (svc != null) {
            svc.setSelfSosActive(true);
        }
    };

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
        binding = FragmentLiveBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        adapter = new MemberListAdapter(memberId -> host.openFinderForMember(memberId));
        binding.recyclerMembers.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.recyclerMembers.setAdapter(adapter);

        binding.btnGrantPerm.setOnClickListener(v -> host.requestMissingPermissions());
        binding.btnFixIdLive.setOnClickListener(v -> host.autoFixDuplicateMemberId());
        binding.btnStartTracking.setOnClickListener(v -> host.startTracking());
        binding.btnStopTracking.setOnClickListener(v -> host.stopTracking());
        binding.btnLiveDial112.setOnClickListener(v -> host.dialEmergencyNumber("112"));
        binding.btnLiveDial1098.setOnClickListener(v -> host.dialEmergencyNumber("1098"));
        binding.btnAckSos.setOnClickListener(v -> {
            TetherService svc = host.getTetherService();
            if (svc != null) {
                svc.acknowledgeSos();
            }
        });
        binding.btnSnoozeLost.setOnClickListener(v -> {
            TetherService svc = host.getTetherService();
            if (svc != null) {
                svc.snoozeAlarm();
            }
        });
        binding.btnAckLost.setOnClickListener(v -> {
            TetherService svc = host.getTetherService();
            if (svc != null) {
                svc.acknowledgeAllAlarms();
            }
        });
        setupSosHold();
    }

    @Override
    public void onStart() {
        super.onStart();
        host.registerSnapshotObserver(this);
        onSnapshotUpdated(host.getLatestSnapshot());
    }

    @Override
    public void onStop() {
        host.unregisterSnapshotObserver(this);
        cancelSosAnimator();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        cancelSosAnimator();
        binding = null;
        super.onDestroyView();
    }

    @Override
    public void onSnapshotUpdated(@Nullable TetherService.ServiceSnapshot snapshot) {
        if (binding == null) {
            return;
        }
        boolean hasBlePerms = PermissionHelper.hasBlePermissions(requireContext());
        binding.bannerPermission.setVisibility(hasBlePerms ? View.GONE : View.VISIBLE);

        if (snapshot == null || snapshot.state == TetherService.State.STOPPED) {
            selfSosActive = false;
            updateSosButtonAppearance();
            binding.progressSosHold.setProgress(0);
            binding.textLiveStatusLine.setText(
                    hasBlePerms ? R.string.status_idle : R.string.status_perm_needed);
            binding.bannerReceiveOnly.setVisibility(View.GONE);
            binding.bannerDupIdLive.setVisibility(View.GONE);
            binding.textCountNear.setText("0");
            binding.textCountFar.setText("0");
            binding.textCountLost.setText("0");
            binding.bannerRemoteSos.setVisibility(View.GONE);
            binding.bannerLostAlarm.setVisibility(View.GONE);
            adapter.submitData(Collections.emptyList(), Collections.emptyMap(), 0L);
            binding.emptyMembers.setVisibility(View.VISIBLE);
            return;
        }

        binding.bannerReceiveOnly.setVisibility(
                snapshot.state == TetherService.State.ACTIVE_SCAN_ONLY ? View.VISIBLE : View.GONE);
        binding.bannerDupIdLive.setVisibility(
                snapshot.duplicateSelfIdDetected ? View.VISIBLE : View.GONE);

        selfSosActive = snapshot.sosBroadcasting;
        updateSosButtonAppearance();

        String code = PacketCodec.formatGroupCode(snapshot.groupId);
        binding.textLiveStatusLine.setText(getString(
                R.string.status_tracking_fmt, snapshot.statusMessage, code, snapshot.memberId));

        int near = 0;
        int far = 0;
        int lost = 0;
        for (MemberStatus s : snapshot.memberStatuses) {
            if (s.getState() == MemberState.NEAR) {
                near++;
            } else if (s.getState() == MemberState.FAR) {
                far++;
            } else {
                lost++;
            }
        }
        binding.textCountNear.setText(String.valueOf(near));
        binding.textCountFar.setText(String.valueOf(far));
        binding.textCountLost.setText(String.valueOf(lost));

        Map<Integer, String> labels =
                snapshot.memberLabels != null ? snapshot.memberLabels : Collections.emptyMap();

        if (snapshot.activeSosIds != null && !snapshot.activeSosIds.isEmpty()) {
            binding.bannerRemoteSos.setVisibility(View.VISIBLE);
            String who = joinNames(snapshot.activeSosIds, labels);
            binding.textRemoteSos.setText(getString(
                    snapshot.sosRinging ? R.string.banner_sos_fmt : R.string.banner_sos_ack_fmt,
                    who));
            binding.btnAckSos.setVisibility(snapshot.sosRinging ? View.VISIBLE : View.GONE);
        } else {
            binding.bannerRemoteSos.setVisibility(View.GONE);
        }

        if (snapshot.alarmRinging && snapshot.unacknowledgedLostIds != null) {
            binding.bannerLostAlarm.setVisibility(View.VISIBLE);
            binding.textLostBanner.setText(getString(
                    R.string.banner_lost_fmt,
                    joinNames(snapshot.unacknowledgedLostIds, labels)));
        } else {
            binding.bannerLostAlarm.setVisibility(View.GONE);
        }

        adapter.submitData(snapshot.memberStatuses, labels, snapshot.nowElapsedMs);
        binding.emptyMembers.setVisibility(
                snapshot.memberStatuses.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupSosHold() {
        binding.btnHoldSos.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            TetherService svc = host.getTetherService();
            if (holdingToTriggerSos) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    holdingToTriggerSos = false;
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    v.setPressed(false);
                    cancelSosAnimator();
                    if (action == MotionEvent.ACTION_UP) {
                        v.performClick();
                    }
                }
                return true;
            }
            if (selfSosActive) {
                if (action == MotionEvent.ACTION_DOWN) {
                    v.setPressed(true);
                } else if (action == MotionEvent.ACTION_UP) {
                    v.setPressed(false);
                    v.performClick();
                    if (svc != null) {
                        svc.setSelfSosActive(false);
                    }
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                }
                return true;
            }
            if (svc == null) {
                if (action == MotionEvent.ACTION_UP) {
                    v.performClick();
                    if (!host.isSosSendEnabled()) {
                        Toast.makeText(
                                requireContext(),
                                R.string.toast_sos_disabled,
                                Toast.LENGTH_SHORT).show();
                        host.navigateToTab(TetherHost.TAB_SETTINGS);
                    } else {
                        Toast.makeText(
                                requireContext(),
                                R.string.status_idle,
                                Toast.LENGTH_SHORT).show();
                    }
                }
                return true;
            }
            if (!host.isSosSendEnabled()) {
                if (action == MotionEvent.ACTION_UP) {
                    v.performClick();
                    Toast.makeText(
                            requireContext(),
                            R.string.toast_sos_disabled,
                            Toast.LENGTH_SHORT).show();
                    host.navigateToTab(TetherHost.TAB_SETTINGS);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                holdingToTriggerSos = true;
                v.getParent().requestDisallowInterceptTouchEvent(true);
                v.setPressed(true);
                startSosAnimator();
                return true;
            }
            return false;
        });
    }

    private void updateSosButtonAppearance() {
        if (binding == null) {
            return;
        }
        Context ctx = requireContext();
        boolean allowed = host.isSosSendEnabled();
        if (selfSosActive) {
            binding.btnHoldSos.setText(R.string.btn_cancel_sos);
            binding.btnHoldSos.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.state_lost)));
            binding.btnHoldSos.setTextColor(ContextCompat.getColor(ctx, R.color.state_lost_on));
            binding.btnHoldSos.setStrokeWidth(0);
        } else if (!allowed) {
            binding.btnHoldSos.setText(R.string.btn_sos_locked);
            binding.btnHoldSos.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.glass_fill_raised)));
            binding.btnHoldSos.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            binding.btnHoldSos.setStrokeWidth(0);
        } else {
            binding.btnHoldSos.setText(R.string.btn_hold_sos);
            binding.btnHoldSos.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.state_lost)));
            binding.btnHoldSos.setTextColor(ContextCompat.getColor(ctx, R.color.state_lost_on));
            binding.btnHoldSos.setStrokeWidth(0);
        }
    }

    private void startSosAnimator() {
        cancelSosAnimator();
        binding.progressSosHold.setVisibility(View.VISIBLE);
        binding.progressSosHold.setProgress(0);
        sosAnimator = ValueAnimator.ofInt(0, 100);
        sosAnimator.setDuration(SOS_HOLD_DURATION_MS);
        sosAnimator.setInterpolator(new LinearInterpolator());
        sosAnimator.addUpdateListener(anim -> {
            if (binding != null) {
                binding.progressSosHold.setProgress((int) anim.getAnimatedValue());
            }
        });
        sosAnimator.start();
        // Deterministic timer ensures SOS triggers at 2.0s even on low-FPS budget phones.
        sosHandler.postDelayed(triggerSosRunnable, SOS_HOLD_DURATION_MS);
    }

    private void cancelSosAnimator() {
        sosHandler.removeCallbacks(triggerSosRunnable);
        if (sosAnimator != null) {
            sosAnimator.cancel();
            sosAnimator = null;
        }
        if (binding != null) {
            binding.progressSosHold.setProgress(0);
            binding.progressSosHold.setVisibility(View.GONE);
        }
    }

    @Override
    public void onPause() {
        holdingToTriggerSos = false;
        super.onPause();
    }

    private String joinNames(List<Integer> ids, Map<Integer, String> labels) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            int id = ids.get(i);
            String custom = labels.get(id);
            if (custom != null && !custom.isEmpty() && !custom.startsWith("Member #")) {
                sb.append(getString(R.string.member_with_id, custom, id));
            } else {
                sb.append(getString(R.string.member_numbered, id));
            }
        }
        return sb.toString();
    }
}
