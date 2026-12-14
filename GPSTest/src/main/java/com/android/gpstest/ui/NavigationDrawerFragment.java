/*
 * Copyright 2014-2018 Google Inc.,
 * University of South Florida (sjbarbeau@gmail.com),
 * Microsoft Corporation,
 * Sean J. Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Portions of code taken from the Google I/0 2014 (https://github.com/google/iosched)
 * and a generated NavigationDrawer app from Android Studio, modified for OneBusAway by USF,
 * modified for GPSTest by Sean J. Barbeau
 */
package com.android.gpstest.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.PathParser;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;

import com.android.gpstest.Application;
import com.android.gpstest.BuildConfig;
import com.android.gpstest.R;
import com.android.gpstest.library.util.IOUtils;
import com.android.gpstest.library.util.LibUIUtils;
import com.android.gpstest.view.ScrimInsetsScrollView;

import java.util.ArrayList;
import java.util.List;

/**
 * Fragment used for managing interactions for and presentation of a navigation drawer.
 * See the <a href="https://developer.android.com/design/patterns/navigation-drawer.html#Interaction">
 * design guidelines</a> for a complete explanation of the behaviors implemented here.
 */
public class NavigationDrawerFragment extends Fragment {

    public static final String TAG = "NavDrawerFragment";

    /**
     * Remember the position of the selected item.
     */
    private static final String STATE_SELECTED_POSITION = "selected_navigation_drawer_position";

    // symbols for navdrawer items (indices must correspond to array below). This is
    // not a list of items that are necessarily *present* in the Nav Drawer; rather,
    // it's a list of all possible items.
    protected static final int NAVDRAWER_ITEM_STATUS = 0;

    protected static final int NAVDRAWER_ITEM_MAP = 1;

    protected static final int NAVDRAWER_ITEM_SKY = 2;

    protected static final int NAVDRAWER_ITEM_SETTINGS = 3;

    protected static final int NAVDRAWER_ITEM_HELP = 4;

    protected static final int NAVDRAWER_ITEM_OPEN_SOURCE = 5;

    protected static final int NAVDRAWER_ITEM_INJECT_PSDS_DATA = 6;

    protected static final int NAVDRAWER_ITEM_INJECT_TIME_DATA = 7;

    protected static final int NAVDRAWER_ITEM_CLEAR_AIDING_DATA = 8;

    protected static final int NAVDRAWER_ITEM_SEND_FEEDBACK = 9;

    protected static final int NAVDRAWER_ITEM_ACCURACY = 10;

    protected static final int NAVDRAWER_ITEM_FLIGHT = 11;

    protected static final int NAVDRAWER_ITEM_CELLULAR = 12;

    protected static final int NAVDRAWER_ITEM_INVALID = -1;

    protected static final int NAVDRAWER_ITEM_SEPARATOR = -2;

    protected static final int NAVDRAWER_ITEM_SEPARATOR_SPECIAL = -3;

    // Currently selected navigation drawer item (must be value of one of the constants above)
    private int mCurrentSelectedPosition = NAVDRAWER_ITEM_STATUS;

    // titles for navdrawer items (indices must correspond to the above)
    private static final int[] NAVDRAWER_TITLE_RES_ID = new int[]{
            R.string.gps_status_title,
            R.string.gps_map_title,
            R.string.gps_sky_title,
            R.string.navdrawer_item_settings,
            R.string.navdrawer_item_help,
            R.string.navdrawer_item_open_source,
            R.string.force_psds_injection,
            R.string.force_time_injection,
            R.string.delete_aiding_data,
            R.string.navdrawer_item_send_feedback,
            R.string.gps_accuracy_title,
            R.string.gps_flight_title,
            R.string.gps_cellular_title
    };

    // icons for navdrawer items (indices must correspond to above array)
    private static final int[] NAVDRAWER_ICON_RES_ID = new int[]{
            R.drawable.ic_wireless,  // Status
            R.drawable.ic_map, // Map
            R.drawable.ic_sky, // Sky
            0, // Settings
            0, // Help
            R.drawable.ic_drawer_github, // Open-source
            R.drawable.ic_inject_psds, // Inject PSDS data
            R.drawable.ic_inject_time, // Inject time data
            R.drawable.ic_delete, // Clear assist data
            0, // Send feedback
            R.drawable.ic_accuracy, // Accuracy
            R.drawable.ic_flight, // Flight
            R.drawable.ic_cellular_tower // Cellular 4G/5G
    };

    // Secondary navdrawer item icons that appear align to right of list item layout
    private static final int[] NAVDRAWER_ICON_SECONDARY_RES_ID = new int[]{
            0,  // Status
            0, // Map
            0, // Sky
            0, // Settings
            0, // Help
            R.drawable.ic_drawer_link, // Open-source
            0, // Inject PSDS data
            0, // Inject time data
            0, // Clear assist data
            0,  // Send feedback
            0,  // Accuracy
            0,  // Flight
            0   // Cellular 4G/5G
    };

    // Icone Material (24x24, stile pieno come le altre) disegnate da path per le voci che non
    // avevano un drawable: cosi' tutte le voci hanno un'icona e il testo resta allineato.
    private static final String ICON_PATH_SETTINGS =
            "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58"
                    + "c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22"
                    + "l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41"
                    + "h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33"
                    + "c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58"
                    + "C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61"
                    + "l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54"
                    + "c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54"
                    + "c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32"
                    + "c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94z"
                    + "M12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z";

    private static final String ICON_PATH_INFO =
            "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z"
                    + "M13,17h-2v-6h2v6zM13,9h-2V7h2v2z";

    private static final String ICON_PATH_FEEDBACK =
            "M20,2H4c-1.1,0 -1.99,0.9 -1.99,2L2,22l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2z"
                    + "M13,14h-2v-2h2v2zM13,10h-2V6h2v4z";

    // Colori Aviation OLED (stessi valori di ui/theme/CockpitTokens.kt)
    private static final int COLOR_INK_PRIMARY = 0xFFF3F5F8;
    private static final int COLOR_INK_SECONDARY = 0xFF9AA3B5;
    private static final int COLOR_INK_DIM = 0xFF646D80;
    private static final int COLOR_ACCENT_SKY = 0xFF4DA3FF;
    private static final int COLOR_PILL_SELECTED = 0x244DA3FF; // AccentSky al 14%
    private static final int COLOR_PILL_RIPPLE = 0x334DA3FF;   // AccentSky al 20%

    // list of navdrawer items that were actually added to the navdrawer, in order
    private List<Integer> mNavDrawerItems = new ArrayList<>();

    // views that correspond to each navdrawer item, null if not yet created
    private View[] mNavDrawerItemViews = null;

    /**
     * A pointer to the current callbacks instance (the Activity).
     */
    private NavigationDrawerCallbacks mCallbacks;

    /**
     * Helper component that ties the action bar to the navigation drawer.
     */
    private ActionBarDrawerToggle mDrawerToggle;

    // Navigation drawer:
    private DrawerLayout mDrawerLayout;

    private View mDrawerItemsListContainer;

    private View mFragmentContainerView;

    private boolean isSignedIn;

    public NavigationDrawerFragment() {
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences sp = Application.Companion.getPrefs();

        if (IOUtils.isShowRadarIntent(Application.Companion.getApp(), getActivity().getIntent())) {
            // If another app (e.g., BenchMap) passed in a ground truth location, show the Accuracy view
            mCurrentSelectedPosition = NAVDRAWER_ITEM_ACCURACY;
            Log.d(TAG, "Using Accuracy position due to RADAR intent = " + mCurrentSelectedPosition);
        } else if (savedInstanceState != null) {
            mCurrentSelectedPosition = savedInstanceState.getInt(STATE_SELECTED_POSITION);
            Log.d(TAG, "Using position from savedInstanceState = " + mCurrentSelectedPosition);
        } else {
            // Try to get the saved position from preferences
            mCurrentSelectedPosition = sp.getInt(STATE_SELECTED_POSITION, NAVDRAWER_ITEM_STATUS);
            Log.d(TAG, "Using position from preferences = " + mCurrentSelectedPosition);
        }

        // Select either the default item (0) or the last selected item.
        selectItem(mCurrentSelectedPosition);
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        // Indicate that this fragment would like to influence the set of actions in the action bar.
        setHasOptionsMenu(true);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        mDrawerItemsListContainer = inflater
                .inflate(R.layout.navdrawer_list, container, false);

        return mDrawerItemsListContainer;
    }

    /**
     * Users of this fragment must call this method to set up the navigation drawer interactions.
     *
     * @param fragmentId   The android:id of this fragment in its activity's layout.
     * @param drawerLayout The DrawerLayout containing this fragment's UI.
     */
    public void setUp(int fragmentId, DrawerLayout drawerLayout) {
        int selfItem = mCurrentSelectedPosition;
        mFragmentContainerView = getActivity().findViewById(fragmentId);
        mDrawerLayout = drawerLayout;

        if (mDrawerLayout == null) {
            return;
        }

        // set a custom shadow that overlays the main content when the drawer opens
        mDrawerLayout.setDrawerShadow(R.drawable.drawer_shadow, GravityCompat.START);
        ScrimInsetsScrollView navDrawer = mDrawerLayout.findViewById(R.id.navdrawer);
        if (selfItem == NAVDRAWER_ITEM_INVALID) {
            // do not show a nav drawer
            if (navDrawer != null) {
                ((ViewGroup) navDrawer.getParent()).removeView(navDrawer);
            }
            mDrawerLayout = null;
            return;
        }

        // populate the nav drawer with the correct items
        populateNavDrawer();

        ActionBar actionBar = getActionBar();
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setHomeButtonEnabled(true);

        // ActionBarDrawerToggle ties together the the proper interactions
        // between the navigation drawer and the action bar app icon.
        mDrawerToggle = new androidx.appcompat.app.ActionBarDrawerToggle(
                getActivity(),                    /* host Activity */
                mDrawerLayout,                    /* DrawerLayout object */
                R.string.navigation_drawer_open,  /* "open drawer" description for accessibility */
                R.string.navigation_drawer_close  /* "close drawer" description for accessibility */
        ) {
            @Override
            public void onDrawerClosed(View drawerView) {
                super.onDrawerClosed(drawerView);
                if (!isAdded()) {
                    return;
                }

                getActivity().supportInvalidateOptionsMenu(); // calls onPrepareOptionsMenu()
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                super.onDrawerOpened(drawerView);
                if (!isAdded()) {
                    return;
                }

                getActivity().supportInvalidateOptionsMenu(); // calls onPrepareOptionsMenu()
            }
        };

        // Defer code dependent on restoration of previous instance state.
        mDrawerLayout.post(new Runnable() {
            @Override
            public void run() {
                mDrawerToggle.syncState();
            }
        });

        mDrawerLayout.setDrawerListener(mDrawerToggle);
    }

    /**
     * Sets the currently selected navigation drawer item, based on the provided position
     * parameter,
     * which must be one of the NAVDRAWER_ITEM_* contants in this class.
     *
     * @param position the item to select in the navigation drawer - must be one of the
     *                 NAVDRAWER_ITEM_* contants in this class
     */
    public void selectItem(int position) {
        setSelectedNavDrawerItem(position);
        if (mDrawerLayout != null && mFragmentContainerView != null) {
            mDrawerLayout.closeDrawer(mFragmentContainerView);
        }
        if (mCallbacks != null) {
            mCallbacks.onNavigationDrawerItemSelected(position);
        }
    }

    /**
     * Set the selected position as a preference
     */
    public void setSavedPosition(int position) {
        SharedPreferences sp = Application.Companion.getPrefs();
        sp.edit().putInt(STATE_SELECTED_POSITION, position).apply();
    }

    /**
     * Sets up the given navdrawer item's appearance to the selected state. Note: this could
     * also be accomplished (perhaps more cleanly) with state-based layouts.
     */
    private void setSelectedNavDrawerItem(int itemId) {
        if (!isNewActivityItem(itemId)) {
            // We only change the selected item if it doesn't launch a new activity
            mCurrentSelectedPosition = itemId;
            setSavedPosition(mCurrentSelectedPosition);
        }

        if (mNavDrawerItemViews != null) {
            for (int i = 0; i < mNavDrawerItemViews.length; i++) {
                if (i < mNavDrawerItems.size()) {
                    int thisItemId = mNavDrawerItems.get(i);
                    formatNavDrawerItem(mNavDrawerItemViews[i], thisItemId, itemId == thisItemId);
                }
            }
        }
    }

    @Override
    public void onAttach(final Context context) {
        super.onAttach(context);
        try {
            mCallbacks = (NavigationDrawerCallbacks) context;
        } catch (ClassCastException e) {
            throw new ClassCastException("Activity must implement NavigationDrawerCallbacks.");
        }
    }

    @Override
    public void onDetach() {
        super.onDetach();
        mCallbacks = null;
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        Log.d(TAG, "Saving position = " + mCurrentSelectedPosition);
        outState.putInt(STATE_SELECTED_POSITION, mCurrentSelectedPosition);
    }

    @Override
    public void onResume() {
        super.onResume();
        populateNavDrawer();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Forward the new configuration the drawer toggle component.
        if (mDrawerToggle != null) {
            mDrawerToggle.onConfigurationChanged(newConfig);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (mDrawerToggle != null && mDrawerToggle.onOptionsItemSelected(item)) {
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private ActionBar getActionBar() {
        return ((AppCompatActivity) getActivity()).getSupportActionBar();
    }

    /**
     * Callbacks interface that all activities using this fragment must implement.
     */
    public interface NavigationDrawerCallbacks {

        /**
         * Called when an item in the navigation drawer is selected.
         */
        void onNavigationDrawerItemSelected(int position);
    }


    /**
     * Populates the navigation drawer with the appropriate items.  This method defines the visual
     * order of the entries in the nav drawer.
     */
    public void populateNavDrawer() {
        mNavDrawerItems.clear();

        mNavDrawerItems.add(NAVDRAWER_ITEM_STATUS);
        mNavDrawerItems.add(NAVDRAWER_ITEM_FLIGHT);
        mNavDrawerItems.add(NAVDRAWER_ITEM_CELLULAR);
        mNavDrawerItems.add(NAVDRAWER_ITEM_MAP);
        mNavDrawerItems.add(NAVDRAWER_ITEM_SKY);
        mNavDrawerItems.add(NAVDRAWER_ITEM_ACCURACY);

        mNavDrawerItems.add(NAVDRAWER_ITEM_SEPARATOR_SPECIAL);

        mNavDrawerItems.add(NAVDRAWER_ITEM_INJECT_PSDS_DATA);
        mNavDrawerItems.add(NAVDRAWER_ITEM_INJECT_TIME_DATA);
        mNavDrawerItems.add(NAVDRAWER_ITEM_CLEAR_AIDING_DATA);

        mNavDrawerItems.add(NAVDRAWER_ITEM_SEPARATOR);

        mNavDrawerItems.add(NAVDRAWER_ITEM_OPEN_SOURCE);

        mNavDrawerItems.add(NAVDRAWER_ITEM_SEPARATOR);

        mNavDrawerItems.add(NAVDRAWER_ITEM_SETTINGS);
        mNavDrawerItems.add(NAVDRAWER_ITEM_HELP);
        mNavDrawerItems.add(NAVDRAWER_ITEM_SEND_FEEDBACK);

        createNavDrawerItems();
    }

    private void createNavDrawerItems() {
        if (mDrawerItemsListContainer == null || getActivity() == null) {
            return;
        }

        // Lo sfondo OLED #0E1015 e' fisso nel layout (coerente con la toolbar unificata).
        // Intestazione: versione con cifre tabulari sotto il nome dell'app.
        TextView subtitle = mDrawerItemsListContainer.findViewById(R.id.navdrawer_header_subtitle);
        if (subtitle != null) {
            subtitle.setText("v" + BuildConfig.VERSION_NAME);
            subtitle.setVisibility(View.VISIBLE);
        }

        // Populate views
        mNavDrawerItemViews = new View[mNavDrawerItems.size()];
        int i = 0;

        LinearLayout listLayout = mDrawerItemsListContainer.findViewById(R.id.navdrawer_items_list);
        listLayout.removeAllViews();

        for (int itemId : mNavDrawerItems) {
            mNavDrawerItemViews[i] = makeNavDrawerItem(itemId, listLayout);
            listLayout.addView(mNavDrawerItemViews[i]);
            ++i;
        }
    }

    private View makeNavDrawerItem(final int itemId, ViewGroup container) {
        boolean selected = mCurrentSelectedPosition == itemId;
        int layoutToInflate;
        if (itemId == NAVDRAWER_ITEM_SEPARATOR) {
            layoutToInflate = R.layout.navdrawer_separator;
        } else if (itemId == NAVDRAWER_ITEM_SEPARATOR_SPECIAL) {
            layoutToInflate = R.layout.navdrawer_separator_special;
        } else {
            layoutToInflate = R.layout.navdrawer_item;
        }
        View view = getActivity().getLayoutInflater().inflate(layoutToInflate, container, false);

        if (isSeparator(itemId)) {
            // we are done
            LibUIUtils.setAccessibilityIgnore(view);
            return view;
        }

        // Pillola arrotondata: tinta AccentSky quando selezionata, ripple al tocco
        view.setBackground(makePillBackground());

        ImageView iconView = view.findViewById(R.id.icon);
        TextView titleView = view.findViewById(R.id.title);
        ImageView secondaryIconView = view.findViewById(R.id.secondary_icon);
        int iconId = itemId >= 0 && itemId < NAVDRAWER_ICON_RES_ID.length ?
                NAVDRAWER_ICON_RES_ID[itemId] : 0;
        int titleId = itemId >= 0 && itemId < NAVDRAWER_TITLE_RES_ID.length ?
                NAVDRAWER_TITLE_RES_ID[itemId] : 0;
        int secondaryIconId = itemId >= 0 && itemId < NAVDRAWER_ICON_SECONDARY_RES_ID.length ?
                NAVDRAWER_ICON_SECONDARY_RES_ID[itemId] : 0;

        // set icon and text (le voci senza drawable usano un'icona vettoriale da path)
        String iconPath = iconId > 0 ? null : getIconPath(itemId);
        iconView.setVisibility(iconId > 0 || iconPath != null ? View.VISIBLE : View.INVISIBLE);
        if (iconId > 0) {
            iconView.setImageResource(iconId);
        } else if (iconPath != null) {
            iconView.setImageDrawable(new PathIconDrawable(iconPath));
        }
        titleView.setText(getString(titleId));

        // Secondary icon
        secondaryIconView.setVisibility(secondaryIconId > 0 ? View.VISIBLE : View.GONE);
        if (secondaryIconId > 0) {
            secondaryIconView.setImageResource(secondaryIconId);
        }

        formatNavDrawerItem(view, itemId, selected);

        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectItem(itemId);
            }
        });

        return view;
    }

    private void formatNavDrawerItem(View view, int itemId, boolean selected) {
        if (isSeparator(itemId)) {
            // Don't do any formatting
            return;
        }

        ImageView iconView = view.findViewById(R.id.icon);
        TextView titleView = view.findViewById(R.id.title);
        ImageView secondaryIconView = view.findViewById(R.id.secondary_icon);

        /**
         * Configure its appearance according to whether or not it's selected.  Certain items
         * (e.g., Settings) don't get formatted upon selection, since they open a new activity.
         */
        if (selected) {
            if (isNewActivityItem(itemId)) {
                // Don't change any formatting, since this is a category that launches a new activity
                return;
            } else {
                // Voce attiva: pillola tintata (stato selected) + testo e icona AccentSky
                view.setSelected(true);
                titleView.setTextColor(COLOR_ACCENT_SKY);
                iconView.setColorFilter(COLOR_ACCENT_SKY);
                secondaryIconView.setColorFilter(COLOR_ACCENT_SKY);
            }
        } else {
            // Show the category as not highlighted, if its not currently selected
            if (itemId != mCurrentSelectedPosition) {
                // Drawer sempre OLED: testo InkPrimary, icona InkSecondary, link esterno InkDim
                view.setSelected(false);
                titleView.setTextColor(COLOR_INK_PRIMARY);
                iconView.setColorFilter(COLOR_INK_SECONDARY);
                secondaryIconView.setColorFilter(COLOR_INK_DIM);
            }
        }
    }

    private boolean isSeparator(int itemId) {
        return itemId == NAVDRAWER_ITEM_SEPARATOR || itemId == NAVDRAWER_ITEM_SEPARATOR_SPECIAL;
    }

    /**
     * Returns true if this is an item that should not allow selection (e.g., Settings),
     * because they launch a new Activity and aren't part of this screen, false if its selectable
     * and changes the current UI via a new fragment
     *
     * @return true if this is an item that should not allow selection (e.g., Settings),
     * because they launch a new Activity and aren't part of this screen, false if its selectable
     * and changes the current UI via a new fragment
     */
    private boolean isNewActivityItem(int itemId) {
        return itemId == NAVDRAWER_ITEM_SETTINGS ||
                itemId == NAVDRAWER_ITEM_HELP ||
                itemId == NAVDRAWER_ITEM_OPEN_SOURCE ||
                itemId == NAVDRAWER_ITEM_INJECT_PSDS_DATA ||
                itemId == NAVDRAWER_ITEM_INJECT_TIME_DATA ||
                itemId == NAVDRAWER_ITEM_CLEAR_AIDING_DATA ||
                itemId == NAVDRAWER_ITEM_SEND_FEEDBACK;
    }

    /** Path dell'icona vettoriale per le voci che non hanno un drawable, oppure null. */
    @Nullable
    private static String getIconPath(int itemId) {
        switch (itemId) {
            case NAVDRAWER_ITEM_SETTINGS:
                return ICON_PATH_SETTINGS;
            case NAVDRAWER_ITEM_HELP:
                return ICON_PATH_INFO;
            case NAVDRAWER_ITEM_SEND_FEEDBACK:
                return ICON_PATH_FEEDBACK;
            default:
                return null;
        }
    }

    /**
     * Sfondo a pillola (raggio pieno) per una voce: AccentSky al 14% quando selezionata,
     * trasparente altrimenti, con ripple AccentSky limitato alla stessa pillola.
     */
    private Drawable makePillBackground() {
        float radius = 24f * getResources().getDisplayMetrics().density;

        GradientDrawable selected = new GradientDrawable();
        selected.setShape(GradientDrawable.RECTANGLE);
        selected.setCornerRadius(radius);
        selected.setColor(COLOR_PILL_SELECTED);

        StateListDrawable content = new StateListDrawable();
        content.addState(new int[]{android.R.attr.state_selected}, selected);
        content.addState(new int[]{}, null);

        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(radius);
        mask.setColor(0xFFFFFFFF);

        return new RippleDrawable(ColorStateList.valueOf(COLOR_PILL_RIPPLE), content, mask);
    }

    /**
     * Drawable minimale che disegna un path SVG in viewport 24x24, tintabile con
     * ImageView.setColorFilter() come gli altri drawable del drawer.
     */
    private static final class PathIconDrawable extends Drawable {
        private static final float VIEWPORT = 24f;
        private final Path mSource;
        private final Path mScaled = new Path();
        private final Matrix mMatrix = new Matrix();
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PathIconDrawable(String pathData) {
            mSource = PathParser.createPathFromPathData(pathData);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(COLOR_INK_SECONDARY);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            float scale = Math.min(bounds.width(), bounds.height()) / VIEWPORT;
            mMatrix.setScale(scale, scale);
            mMatrix.postTranslate(bounds.left, bounds.top);
            mSource.transform(mMatrix, mScaled);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            canvas.drawPath(mScaled, mPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            mPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return -1;
        }

        @Override
        public int getIntrinsicHeight() {
            return -1;
        }
    }
}
