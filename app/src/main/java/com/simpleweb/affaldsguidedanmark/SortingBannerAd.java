package com.simpleweb.affaldsguidedanmark;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

/** Owns one shared banner for the lifetime of the activity. */
final class SortingBannerAd implements DefaultLifecycleObserver {
    private final AppCompatActivity activity;
    private final LinearLayout container;
    private final ConsentInformation consent;
    private AdView banner;
    private boolean wanted;
    private boolean obscured;
    private boolean destroyed;
    private boolean requested;

    SortingBannerAd(AppCompatActivity activity, LinearLayout container) {
        this.activity = activity;
        this.container = container;
        consent = UserMessagingPlatform.getConsentInformation(activity);
        activity.getLifecycle().addObserver(this);
    }

    void show() {
        wanted = true;
        if (!BuildConfig.DEBUG && (!BuildConfig.ADMOB_CONFIGURED || BuildConfig.ADMOB_BANNER_ID.isEmpty())) return;
        if (banner != null) {
            container.setVisibility(obscured ? View.INVISIBLE : View.VISIBLE);
            if (!obscured) banner.resume();
            return;
        }
        if (requested) return;
        int width = Math.round(activity.getResources().getDisplayMetrics().widthPixels
                / activity.getResources().getDisplayMetrics().density);
        int height = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, width)
                .getHeightInPixels(activity);
        container.setMinimumHeight(height + Math.round(44 * activity.getResources().getDisplayMetrics().density));
        container.setVisibility(View.INVISIBLE);
        requested = true;
        consent.requestConsentInfoUpdate(activity,
                new ConsentRequestParameters.Builder().build(),
                () -> {
                    if (destroyed || activity.isFinishing()) return;
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(
                            activity, error -> loadIfAllowed());
                },
                error -> loadIfAllowed());
    }

    private void loadIfAllowed() {
        if (destroyed || activity.isFinishing() || !consent.canRequestAds()) {
            container.setVisibility(View.GONE);
            requested = false;
            return;
        }
        MobileAds.initialize(activity, status -> container.post(this::loadBanner));
    }

    private void loadBanner() {
        if (destroyed || banner != null) return;
        container.post(() -> {
            if (destroyed || banner != null) return;
            int width = Math.round(container.getWidth()
                    / container.getResources().getDisplayMetrics().density);
            if (width <= 0) {
                requested = false;
                return;
            }
            TextView label = new TextView(activity);
            label.setText(R.string.sorting_ad_label);
            label.setTextSize(11);
            container.addView(label);
            banner = new AdView(activity);
            banner.setAdUnitId(BuildConfig.DEBUG
                    ? "ca-app-pub-3940256099942544/6300978111" : BuildConfig.ADMOB_BANNER_ID);
            banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(
                    activity, width));
            container.addView(banner);
            if (consent.getPrivacyOptionsRequirementStatus()
                    == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED) {
                TextView privacy = new TextView(activity);
                privacy.setText(R.string.sorting_ad_privacy);
                privacy.setTextSize(12);
                privacy.setPadding(8, 12, 8, 12);
                privacy.setOnClickListener(view -> showPrivacyOptions());
                container.addView(privacy);
            }
            // The loading placeholder must not leave unused space beneath a loaded ad.
            container.setMinimumHeight(0);
            banner.setAdListener(new AdListener() {
                @Override public void onAdLoaded() {
                    if (!destroyed && wanted) container.setVisibility(obscured ? View.INVISIBLE : View.VISIBLE);
                }
            });
            banner.loadAd(new AdRequest.Builder().build());
        });
    }

    void showPrivacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(activity, error -> {
            if (destroyed || error != null) return;
            if (banner != null) banner.destroy();
            banner = null;
            container.removeAllViews();
            container.setVisibility(View.GONE);
            requested = false;
            if (wanted) show();
        });
    }

    void setObscured(boolean obscured) {
        this.obscured = obscured;
        if (!wanted) return;
        container.setVisibility(obscured || banner == null ? View.INVISIBLE : View.VISIBLE);
        if (banner != null) {
            if (obscured) banner.pause();
            else banner.resume();
        }
    }

    void hide() {
        wanted = false;
        if (banner != null) banner.pause();
        container.setVisibility(View.GONE);
    }

    @Override public void onResume(@NonNull LifecycleOwner owner) {
        if (banner != null && wanted && !obscured) banner.resume();
    }

    @Override public void onPause(@NonNull LifecycleOwner owner) {
        if (banner != null) banner.pause();
    }

    @Override public void onDestroy(@NonNull LifecycleOwner owner) {
        destroyed = true;
        if (banner != null) banner.destroy();
        container.removeAllViews();
    }
}
