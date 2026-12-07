package us.zoom.sdkhelper;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import us.zoom.sdk.IMeetingInviteMenuItem;
import us.zoom.sdk.JoinMeetingOptions;
import us.zoom.sdk.JoinMeetingParams;
import us.zoom.sdk.MeetingError;
import us.zoom.sdk.MeetingParameter;
import us.zoom.sdk.MeetingService;
import us.zoom.sdk.MeetingServiceListener;
import us.zoom.sdk.MeetingSettingsHelper;
import us.zoom.sdk.MeetingStatus;
import us.zoom.sdk.SmsService;
import us.zoom.sdk.VideoScene;
import us.zoom.sdk.ZoomError;
import us.zoom.sdk.ZoomSDK;
import us.zoom.sdk.ZoomSDKInitParams;
import us.zoom.sdk.ZoomSDKInitializeListener;
import us.zoom.sdk.ZoomSDKRawDataMemoryMode;
import us.zoom.sdk.ZoomUIDelegate;
import us.zoom.sdk.ZoomUIService;

public class ZoomMeetingHelper {
    private static final String TAG = "ZoomMeetingHelper";
    private static final String ZOOM_DOMAIN = "zoom.us";

    private static ZoomMeetingHelper instance;

    private final ZoomSDK mZoomSDK;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<MeetingServiceListener> mExternalListeners = new CopyOnWriteArrayList<>();

    private Context mAppContext;
    private String mClientId;
    private String mClientSecret;
    private boolean mIsInitializing = false;
    private boolean mMeetingListenerRegistered = false;
    private PendingJoinRequest mPendingJoinRequest;

    private static final class PendingJoinRequest {
        final WeakReference<Context> contextRef;
        final String meetingId;
        final String passcode;
        final String displayName;
        final String customerKey;

        PendingJoinRequest(Context context, String meetingId, String passcode, String displayName, String customerKey) {
            this.contextRef = new WeakReference<>(context);
            this.meetingId = meetingId;
            this.passcode = passcode;
            this.displayName = displayName;
            this.customerKey = customerKey;
        }
    }

    private final MeetingServiceListener mInternalMeetingListener = new MeetingServiceListener() {
        @Override
        public void onMeetingStatusChanged(MeetingStatus meetingStatus, int errorCode, int internalErrorCode) {
            Log.d(TAG, "onMeetingStatusChanged: status=" + meetingStatus + ", errorCode=" + errorCode + ", internalErrorCode=" + internalErrorCode);
            if (meetingStatus == MeetingStatus.MEETING_STATUS_FAILED && mAppContext != null) {
                showToast(mAppContext, R.string.zoom_meeting_failed);
            }
            Runnable notify = () -> {
                for (MeetingServiceListener listener : mExternalListeners) {
                    listener.onMeetingStatusChanged(meetingStatus, errorCode, internalErrorCode);
                }
            };
            if (Looper.myLooper() == Looper.getMainLooper()) {
                notify.run();
            } else {
                mMainHandler.post(notify);
            }
        }

        @Override
        public void onMeetingParameterNotification(MeetingParameter meetingParameter) {
            Runnable notify = () -> {
                for (MeetingServiceListener listener : mExternalListeners) {
                    listener.onMeetingParameterNotification(meetingParameter);
                }
            };
            if (Looper.myLooper() == Looper.getMainLooper()) {
                notify.run();
            } else {
                mMainHandler.post(notify);
            }
        }
    };

    private ZoomMeetingHelper() {
        mZoomSDK = ZoomSDK.getInstance();
    }

    public static synchronized ZoomMeetingHelper getInstance() {
        if (instance == null) {
            instance = new ZoomMeetingHelper();
        }
        return instance;
    }

    public synchronized void initSDK(Context context, String clientId, String clientSecret, final ZoomSDKInitializeListener listener) {
        if (context == null) {
            Log.e(TAG, "initSDK called with null context");
            return;
        }

        mAppContext = context.getApplicationContext();
        mClientId = clientId;
        mClientSecret = clientSecret;

        if (mZoomSDK.isInitialized()) {
            mIsInitializing = false;
            configureSDK();
            if (listener != null) {
                listener.onZoomSDKInitializeResult(ZoomError.ZOOM_ERROR_SUCCESS, 0);
            }
            return;
        }

        if (mIsInitializing) {
            Log.d(TAG, "Zoom SDK initialization already in progress");
            return;
        }

        String jwtToken = JwtUtils.createJWTToken(clientId, clientSecret);
        if (TextUtils.isEmpty(jwtToken)) {
            Log.e(TAG, "Cannot initialize Zoom SDK: empty JWT token");
            if (listener != null) {
                listener.onZoomSDKInitializeResult(ZoomError.ZOOM_ERROR_INVALID_ARGUMENTS, 0);
            }
            return;
        }

        mIsInitializing = true;

        ZoomSDKInitParams initParams = new ZoomSDKInitParams();
        initParams.jwtToken = jwtToken;
        initParams.domain = ZOOM_DOMAIN;
        initParams.enableLog = true;
        initParams.enableGenerateDump = true;
        initParams.logSize = 5;
        initParams.videoRawDataMemoryMode = ZoomSDKRawDataMemoryMode.ZoomSDKRawDataMemoryModeStack;

        Runnable initRunnable = () -> mZoomSDK.initialize(mAppContext, new ZoomSDKInitializeListener() {
            @Override
            public void onZoomSDKInitializeResult(int errorCode, int internalErrorCode) {
                Log.d(TAG, "onZoomSDKInitializeResult: errorCode=" + errorCode + ", internalErrorCode=" + internalErrorCode);
                PendingJoinRequest pending;
                synchronized (ZoomMeetingHelper.this) {
                    mIsInitializing = false;
                    if (errorCode == ZoomError.ZOOM_ERROR_SUCCESS) {
                        configureSDK();
                    }
                    pending = mPendingJoinRequest;
                    mPendingJoinRequest = null;
                }

                if (errorCode == ZoomError.ZOOM_ERROR_SUCCESS && pending != null) {
                    Context launchCtx = pending.contextRef.get();
                    if (launchCtx == null) {
                        launchCtx = mAppContext;
                    }
                    if (launchCtx != null) {
                        executeJoinMeeting(launchCtx, pending.meetingId, pending.passcode, pending.displayName, pending.customerKey);
                    }
                } else if (errorCode != ZoomError.ZOOM_ERROR_SUCCESS && pending != null && mAppContext != null) {
                    showToast(mAppContext, R.string.zoom_init_failed);
                }

                if (listener != null) {
                    listener.onZoomSDKInitializeResult(errorCode, internalErrorCode);
                }
            }

            @Override
            public void onZoomAuthIdentityExpired() {
                Log.w(TAG, "onZoomAuthIdentityExpired - refreshing SDK auth");
                synchronized (ZoomMeetingHelper.this) {
                    mIsInitializing = false;
                }
                if (mAppContext != null && !TextUtils.isEmpty(mClientId) && !TextUtils.isEmpty(mClientSecret) && !mZoomSDK.isInitialized()) {
                    initSDK(mAppContext, mClientId, mClientSecret, null);
                }
                if (listener != null) {
                    listener.onZoomAuthIdentityExpired();
                }
            }
        }, initParams);

        if (Looper.myLooper() == Looper.getMainLooper()) {
            initRunnable.run();
        } else {
            mMainHandler.post(initRunnable);
        }
    }

    private void configureSDK() {
        ZoomUIService uiService = mZoomSDK.getZoomUIService();
        if (uiService != null) {
            uiService.enableMinimizeMeeting(true);
            uiService.disablePIPMode(false);
            uiService.setZoomUIDelegate(new ZoomUIDelegate() {
                @Override
                public boolean onClickInviteButton(Context context, List<IMeetingInviteMenuItem> list) {
                    return false;
                }

                @Override
                public void afterMeetingMinimized(Activity activity) {
                    Log.d(TAG, "Meeting Minimized");
                    if (activity == null) return;
                    try {
                        Intent intent = activity.getPackageManager().getLaunchIntentForPackage(activity.getPackageName());
                        if (intent == null) {
                            intent = new Intent(Intent.ACTION_MAIN);
                            intent.addCategory(Intent.CATEGORY_LAUNCHER);
                            intent.setPackage(activity.getPackageName());
                        }
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                        activity.startActivity(intent);
                    } catch (Exception e) {
                        Log.e(TAG, "Error bringing app to front", e);
                    }
                }

                @Override
                public boolean onClickEndButton() {
                    return false;
                }

                @Override
                public boolean onClickAudioButton() {
                    return false;
                }

                @Override
                public boolean onClickVideoButton() {
                    return false;
                }

                @Override
                public boolean onClickShareButton() {
                    return false;
                }

                @Override
                public boolean onClickMoreButton() {
                    return false;
                }

                @Override
                public boolean onClickParticipantsButton() {
                    return false;
                }

                @Override
                public void onVideoSceneChanged(VideoScene videoScene, VideoScene videoScene1) {
                }
            });
        }

        MeetingSettingsHelper settingsHelper = mZoomSDK.getMeetingSettingsHelper();
        if (settingsHelper != null) {
            settingsHelper.enable720p(false);
            settingsHelper.enableShowMyMeetingElapseTime(true);
            settingsHelper.setNoLeaveMeetingButtonForHostEnabled(false);
            settingsHelper.disableLeaveMeetingWhenTaskRemoved(false);
            settingsHelper.disableAutoShowSelectJoinAudioDlgWhenJoinMeeting(false);
        }

        SmsService smsService = mZoomSDK.getSmsService();
        if (smsService != null) {
            smsService.enableZoomAuthRealNameMeetingUIShown(true);
        }

        MeetingService meetingService = mZoomSDK.getMeetingService();
        if (meetingService != null && !mMeetingListenerRegistered) {
            meetingService.addListener(mInternalMeetingListener);
            mMeetingListenerRegistered = true;
        }
    }

    /**
     * Checks if the overlay permission (Display over other apps) is granted.
     * Required for Zoom's "Mini Meeting" (floating window) window.
     */
    public boolean checkOverlayPermission(Activity activity) {
        if (activity == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(activity);
        }
        return true;
    }

    private Activity unwrapActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return null;
    }

    public int joinMeeting(Context context, String meetingId, String passcode, String displayName, String customerKey) {
        if (context == null) {
            Log.e(TAG, "joinMeeting called with null context");
            return MeetingError.MEETING_ERROR_INVALID_ARGUMENTS;
        }

        String sanitizedMeetingId = meetingId == null ? "" : meetingId.trim().replaceAll("[\\s-]+", "");
        if (TextUtils.isEmpty(sanitizedMeetingId)) {
            Log.e(TAG, "joinMeeting called with empty meetingId");
            showToast(context, R.string.zoom_invalid_meeting_id);
            return MeetingError.MEETING_ERROR_INVALID_ARGUMENTS;
        }

        if (!mZoomSDK.isInitialized()) {
            synchronized (this) {
                if (mAppContext == null) {
                    mAppContext = context.getApplicationContext();
                }
                if (!TextUtils.isEmpty(mClientId) && !TextUtils.isEmpty(mClientSecret)) {
                    mPendingJoinRequest = new PendingJoinRequest(context, sanitizedMeetingId, passcode, displayName, customerKey);
                    showToast(context, R.string.zoom_initializing_meeting);
                    initSDK(mAppContext, mClientId, mClientSecret, null);
                    return MeetingError.MEETING_ERROR_SUCCESS;
                }
            }
            Log.e(TAG, "SDK not initialized and credentials unavailable.");
            showToast(context, R.string.zoom_init_failed);
            return MeetingError.MEETING_ERROR_INVALID_STATUS;
        }

        return executeJoinMeeting(context, sanitizedMeetingId, passcode, displayName, customerKey);
    }

    private int executeJoinMeeting(Context context, String meetingId, String passcode, String displayName, String customerKey) {
        MeetingService meetingService = mZoomSDK.getMeetingService();
        if (meetingService == null) {
            Log.e(TAG, "MeetingService is null");
            showToast(context, R.string.zoom_join_failed);
            return MeetingError.MEETING_ERROR_INVALID_STATUS;
        }

        Activity activity = unwrapActivity(context);
        boolean hasOverlayPermission = activity != null && checkOverlayPermission(activity);

        ZoomUIService uiService = mZoomSDK.getZoomUIService();
        if (uiService != null) {
            uiService.enableMinimizeMeeting(hasOverlayPermission);
        }

        String resolvedName = TextUtils.isEmpty(displayName)
                ? context.getString(R.string.zoom_default_display_name)
                : displayName.trim();

        JoinMeetingParams params = new JoinMeetingParams();
        params.meetingNo = meetingId;
        params.displayName = resolvedName;
        params.password = passcode != null ? passcode : "";

        JoinMeetingOptions options = new JoinMeetingOptions();
        options.customer_key = customerKey;
        options.no_meeting_end_message = false; // Ensure leave dialog shows
        options.no_dial_in_via_phone = true; // Disabled since CALL_PHONE is removed for Play Store compliance
        options.no_dial_out_to_phone = true;

        Context launchContext = activity != null ? activity : context;
        Log.d(TAG, "Joining meeting: " + meetingId + " as " + resolvedName);
        int result = meetingService.joinMeetingWithParams(launchContext, params, options);
        if (result != MeetingError.MEETING_ERROR_SUCCESS) {
            Log.e(TAG, "joinMeetingWithParams failed with error code: " + result);
            showToast(context, R.string.zoom_join_failed);
        }
        return result;
    }

    public boolean isInitialized() {
        return mZoomSDK.isInitialized();
    }

    public boolean isMeetingOngoing() {
        if (!isInitialized()) return false;
        MeetingService meetingService = mZoomSDK.getMeetingService();
        if (meetingService == null) return false;
        MeetingStatus status = meetingService.getMeetingStatus();
        return status != null
                && status != MeetingStatus.MEETING_STATUS_IDLE
                && status != MeetingStatus.MEETING_STATUS_FAILED
                && status != MeetingStatus.MEETING_STATUS_ENDED;
    }

    public void returnToMeeting(Context context) {
        if (!isInitialized() || context == null) return;
        MeetingService meetingService = mZoomSDK.getMeetingService();
        if (meetingService == null) return;
        Activity activity = unwrapActivity(context);
        Context launchContext = activity != null ? activity : context;
        try {
            meetingService.returnToMeeting(launchContext);
        } catch (Exception e) {
            Log.e(TAG, "Error returning to meeting", e);
        }
    }

    public void leaveMeeting(boolean endIfHost) {
        if (isInitialized() && mZoomSDK.getMeetingService() != null) {
            mZoomSDK.getMeetingService().leaveCurrentMeeting(endIfHost);
        }
    }

    public void showMiniMeetingWindow() {
        if (isInitialized() && mZoomSDK.getZoomUIService() != null) {
            try {
                mZoomSDK.getZoomUIService().showMiniMeetingWindow();
            } catch (Exception e) {
                Log.e(TAG, "Error showing mini meeting window", e);
            }
        }
    }

    public void hideMiniMeetingWindow() {
        if (isInitialized() && mZoomSDK.getZoomUIService() != null) {
            try {
                mZoomSDK.getZoomUIService().hideMiniMeetingWindow();
            } catch (Exception e) {
                Log.e(TAG, "Error hiding mini meeting window", e);
            }
        }
    }

    public void addMeetingServiceListener(MeetingServiceListener listener) {
        if (listener != null && !mExternalListeners.contains(listener)) {
            mExternalListeners.add(listener);
        }
    }

    public void removeMeetingServiceListener(MeetingServiceListener listener) {
        if (listener != null) {
            mExternalListeners.remove(listener);
        }
    }

    private void showToast(Context context, int stringResId) {
        if (context == null) return;
        Context toastContext = context.getApplicationContext();
        mMainHandler.post(() -> Toast.makeText(toastContext, stringResId, Toast.LENGTH_LONG).show());
    }
}
