package com.example.screenopen;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.fragment.app.Fragment;

import com.pushwoosh.internal.SdkScreen;

public class StubSdkScreenFragment extends Fragment implements SdkScreen {
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return new View(inflater.getContext());
    }
}
