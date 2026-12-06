package com.simpleweb.affaldsguidedanmark;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

public class PrivacyPolicyFragment extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_privacy_policy, container, false);
        InfoPageText.set(view.findViewById(R.id.privacyPageBody), "android.privacy.body");
        android.widget.TextView body = view.findViewById(R.id.privacyPageBody);
        android.widget.Button privacy = new android.widget.Button(requireContext());
        privacy.setText(R.string.sorting_ad_privacy);
        privacy.setAllCaps(false);
        privacy.setOnClickListener(button -> ((MainActivity) requireActivity()).showAdPrivacyOptions());
        ((android.widget.LinearLayout) body.getParent()).addView(privacy);
        privacy.setVisibility(com.google.android.ump.UserMessagingPlatform.getConsentInformation(requireContext())
                .getPrivacyOptionsRequirementStatus() == com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                ? View.VISIBLE : View.GONE);
        return view;
    }
}
