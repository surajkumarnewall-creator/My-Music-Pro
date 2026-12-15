package com.mymusic.pro;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 101;
    private static final String PREFS_NAME = "MyMusicProPrefs";

    static class Song {
        long id;
        String title;
        String rawArtist;
        List<String> splitArtists;
        String album;
        String folder;
        long duration;
        Uri uri;

        Song(long id, String title, String rawArtist, List<String> splitArtists, String album, String folder, long duration, Uri uri) {
            this.id = id;
            this.title = title;
            this.rawArtist = rawArtist;
            this.splitArtists = splitArtists;
            this.album = album;
            this.folder = folder;
            this.duration = duration;
            this.uri = uri;
        }
    }

    private SharedPreferences prefs;
    private int accentColor = Color.parseColor("#1DB954");
    private boolean isAmoledBlack = false;
    private boolean isRoundArt = false;
    private String artistSeparators = ",;&/";
    private String allowedFolderFilter = "";
    private Set<String> likedSongIds = new HashSet<>();

    private final List<Song> allSongs = new ArrayList<>();
    private final List<Song> displayedSongs = new ArrayList<>();
    private final List<String> artistList = new ArrayList<>();
    private String selectedArtistFilter = null;

    private ExoPlayer player;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private Virtualizer virtualizer;
    private LoudnessEnhancer loudnessEnhancer;
    private boolean eqEnabled = true;

    private int currentTab = 0; // 0: Songs, 1: Artists, 2: Liked, 3: Equalizer, 4: Customize
    private int currentIndex = -1;
    private boolean isShuffle = false;
    private boolean isRepeat = false;

    // UI References
    private LinearLayout rootLayout, headerLayout, miniPlayerContainer, eqContainer, settingsContainer;
    private RecyclerView recyclerView;
    private SongAdapter songAdapter;
    private ArtistAdapter artistAdapter;
    private TextView miniTitle, miniArtist, txtSongCount, txtCurrentTime, txtTotalTime, txtAudioBadge;
    private ImageView miniArt;
    private ImageButton btnPlayPause, btnNext, btnPrev, btnShuffle, btnRepeat, btnLikeCurrent;
    private SeekBar seekBar;
    private EditText searchBox;
    private final TextView[] tabButtons = new TextView[5];

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateSeekRunnable = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) {
                long pos = player.getCurrentPosition();
                long dur = player.getDuration();
                if (dur > 0) {
                    seekBar.setMax((int) dur);
                    seekBar.setProgress((int) pos);
                    txtCurrentTime.setText(formatTime(pos));
                    txtTotalTime.setText(formatTime(dur));
                }
                handler.postDelayed(this, 400);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        loadPreferences();
        initExoPlayer();
        buildMainUI();
        checkPermissionsAndLoad();
    }

    private void loadPreferences() {
        accentColor = prefs.getInt("accentColor", Color.parseColor("#1DB954"));
        isAmoledBlack = prefs.getBoolean("isAmoledBlack", false);
        isRoundArt = prefs.getBoolean("isRoundArt", false);
        artistSeparators = prefs.getString("artistSeparators", ",;&/");
        allowedFolderFilter = prefs.getString("allowedFolderFilter", "");
        eqEnabled = prefs.getBoolean("eqEnabled", true);
        likedSongIds = new HashSet<>(prefs.getStringSet("likedSongs", new HashSet<>()));
    }

    private void saveLikedSongs() {
        prefs.edit().putStringSet("likedSongs", likedSongIds).apply();
    }

    private int getBgColor() {
        return isAmoledBlack ? Color.BLACK : Color.parseColor("#121212");
    }

    private int getCardColor() {
        return isAmoledBlack ? Color.parseColor("#141414") : Color.parseColor("#1E1E1E");
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private void initExoPlayer() {
        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();

        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .build();

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_ENDED) {
                    if (isRepeat) {
                        player.seekTo(0);
                        player.play();
                    } else {
                        playNext();
                    }
                } else if (playbackState == Player.STATE_READY) {
                    long dur = player.getDuration();
                    if (dur > 0) {
                        seekBar.setMax((int) dur);
                        txtTotalTime.setText(formatTime(dur));
                    }
                    setupAudioEffects(player.getAudioSessionId());
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                btnPlayPause.setImageResource(isPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
                if (isPlaying) {
                    handler.removeCallbacks(updateSeekRunnable);
                    handler.post(updateSeekRunnable);
                }
            }
        });
    }

    private void setupAudioEffects(int sessionId) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return;
        try {
            if (equalizer == null) {
                equalizer = new Equalizer(0, sessionId);
                equalizer.setEnabled(eqEnabled);
                // Restore saved band levels
                short bands = equalizer.getNumberOfBands();
                for (short i = 0; i < bands; i++) {
                    int savedLevel = prefs.getInt("eq_band_" + i, Integer.MIN_VALUE);
                    if (savedLevel != Integer.MIN_VALUE) {
                        equalizer.setBandLevel(i, (short) savedLevel);
                    }
                }
            }
            if (bassBoost == null) {
                bassBoost = new BassBoost(0, sessionId);
                bassBoost.setEnabled(eqEnabled);
                short savedBass = (short) prefs.getInt("eq_bass", 0);
                if (bassBoost.getStrengthSupported()) {
                    bassBoost.setStrength(savedBass);
                }
            }
            if (virtualizer == null) {
                virtualizer = new Virtualizer(0, sessionId);
                virtualizer.setEnabled(eqEnabled);
                short savedVirt = (short) prefs.getInt("eq_virt", 0);
                if (virtualizer.getStrengthSupported()) {
                    virtualizer.setStrength(savedVirt);
                }
            }
            if (loudnessEnhancer == null) {
                loudnessEnhancer = new LoudnessEnhancer(sessionId);
                loudnessEnhancer.setEnabled(eqEnabled);
                int savedGain = prefs.getInt("eq_preamp", 0);
                loudnessEnhancer.setTargetGain(savedGain);
            }
        } catch (Exception ignored) {
        }
    }

    private void buildMainUI() {
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(getBgColor());
        rootLayout.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Header
        headerLayout = new LinearLayout(this);
        headerLayout.setOrientation(LinearLayout.VERTICAL);
        headerLayout.setPadding(dp(16), dp(14), dp(16), dp(8));
        headerLayout.setBackgroundColor(getBgColor());

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView appTitle = new TextView(this);
        appTitle.setText("My Music");
        appTitle.setTextColor(Color.WHITE);
        appTitle.setTextSize(24);
        appTitle.setTypeface(null, Typeface.BOLD);
        appTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        txtAudioBadge = new TextView(this);
        txtAudioBadge.setText("HI-RES AUDIO");
        txtAudioBadge.setTextColor(accentColor);
        txtAudioBadge.setTextSize(10);
        txtAudioBadge.setTypeface(null, Typeface.BOLD);
        txtAudioBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setStroke(dp(1), accentColor);
        badgeBg.setCornerRadius(dp(6));
        txtAudioBadge.setBackground(badgeBg);

        txtSongCount = new TextView(this);
        txtSongCount.setText("  0");
        txtSongCount.setTextColor(Color.parseColor("#B3B3B3"));
        txtSongCount.setTextSize(13);

        titleRow.addView(appTitle);
        titleRow.addView(txtAudioBadge);
        titleRow.addView(txtSongCount);
        headerLayout.addView(titleRow);

        // Search Box
        searchBox = new EditText(this);
        searchBox.setHint("Search songs, artists, albums...");
        searchBox.setHintTextColor(Color.parseColor("#8E8E8E"));
        searchBox.setTextColor(Color.WHITE);
        searchBox.setTextSize(14);
        searchBox.setSingleLine(true);
        searchBox.setPadding(dp(14), dp(9), dp(14), dp(9));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.parseColor("#242424"));
        searchBg.setCornerRadius(dp(8));
        searchBox.setBackground(searchBg);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.topMargin = dp(10);
        searchBox.setLayoutParams(searchParams);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshCurrentList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        headerLayout.addView(searchBox);

        // Navigation Chips Row (Spotify Style)
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams tabScrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabScrollParams.topMargin = dp(10);
        tabScroll.setLayoutParams(tabScrollParams);

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] tabNames = {"Songs", "Artists", "Liked", "Equalizer", "Customize"};
        for (int i = 0; i < tabNames.length; i++) {
            final int tabIdx = i;
            TextView chip = new TextView(this);
            chip.setText(tabNames[i]);
            chip.setTextSize(13);
            chip.setTypeface(null, Typeface.BOLD);
            chip.setPadding(dp(14), dp(7), dp(14), dp(7));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.rightMargin = dp(8);
            chip.setLayoutParams(cp);
            chip.setOnClickListener(v -> switchTab(tabIdx));
            tabButtons[i] = chip;
            tabRow.addView(chip);
        }
        tabScroll.addView(tabRow);
        headerLayout.addView(tabScroll);
        rootLayout.addView(headerLayout);

        // Center Content Area (FrameLayout switching RecyclerView / Equalizer / Customize)
        FrameLayout centerFrame = new FrameLayout(this);
        centerFrame.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        recyclerView = new RecyclerView(this);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        songAdapter = new SongAdapter();
        artistAdapter = new ArtistAdapter();
        recyclerView.setAdapter(songAdapter);
        centerFrame.addView(recyclerView);

        // Equalizer Screen
        ScrollView eqScroll = new ScrollView(this);
        eqContainer = new LinearLayout(this);
        eqContainer.setOrientation(LinearLayout.VERTICAL);
        eqContainer.setPadding(dp(16), dp(12), dp(16), dp(24));
        eqScroll.addView(eqContainer);
        eqScroll.setVisibility(View.GONE);
        centerFrame.addView(eqScroll);

        // Customize Screen
        ScrollView settingsScroll = new ScrollView(this);
        settingsContainer = new LinearLayout(this);
        settingsContainer.setOrientation(LinearLayout.VERTICAL);
        settingsContainer.setPadding(dp(16), dp(12), dp(16), dp(24));
        settingsScroll.addView(settingsContainer);
        settingsScroll.setVisibility(View.GONE);
        centerFrame.addView(settingsScroll);

        rootLayout.addView(centerFrame);

        // Bottom Player Card
        buildBottomPlayer();
        rootLayout.addView(miniPlayerContainer);

        setContentView(rootLayout);
        updateTabStyles();
    }

    private void buildBottomPlayer() {
        miniPlayerContainer = new LinearLayout(this);
        miniPlayerContainer.setOrientation(LinearLayout.VERTICAL);
        miniPlayerContainer.setPadding(dp(14), dp(10), dp(14), dp(12));

        GradientDrawable playerBg = new GradientDrawable();
        playerBg.setColor(getCardColor());
        playerBg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        miniPlayerContainer.setBackground(playerBg);

        LinearLayout infoRow = new LinearLayout(this);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);

        miniArt = new ImageView(this);
        LinearLayout.LayoutParams artParams = new LinearLayout.LayoutParams(dp(46), dp(46));
        artParams.rightMargin = dp(12);
        miniArt.setLayoutParams(artParams);
        miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArt.setImageResource(R.drawable.ic_launcher);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        miniTitle = new TextView(this);
        miniTitle.setText("Tap a song to play");
        miniTitle.setTextColor(Color.WHITE);
        miniTitle.setTextSize(15);
        miniTitle.setTypeface(null, Typeface.BOLD);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        miniTitle.setSelected(true);

        miniArtist = new TextView(this);
        miniArtist.setText("My Music Offline");
        miniArtist.setTextColor(Color.parseColor("#B3B3B3"));
        miniArtist.setTextSize(12);
        miniArtist.setSingleLine(true);

        textCol.addView(miniTitle);
        textCol.addView(miniArtist);

        btnLikeCurrent = new ImageButton(this);
        btnLikeCurrent.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        btnLikeCurrent.setBackgroundColor(Color.TRANSPARENT);
        btnLikeCurrent.setImageResource(android.R.drawable.btn_star_big_off);
        btnLikeCurrent.setColorFilter(Color.parseColor("#B3B3B3"));
        btnLikeCurrent.setOnClickListener(v -> toggleLikeCurrentSong());

        infoRow.addView(miniArt);
        infoRow.addView(textCol);
        infoRow.addView(btnLikeCurrent);
        miniPlayerContainer.addView(infoRow);

        // SeekBar Row
        LinearLayout seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams seekRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        seekRowParams.topMargin = dp(4);
        seekRow.setLayoutParams(seekRowParams);

        txtCurrentTime = new TextView(this);
        txtCurrentTime.setText("0:00");
        txtCurrentTime.setTextColor(Color.parseColor("#B3B3B3"));
        txtCurrentTime.setTextSize(11);

        seekBar = new SeekBar(this);
        seekBar.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        seekBar.getProgressDrawable().setColorFilter(accentColor, PorterDuff.Mode.SRC_IN);
        seekBar.getThumb().setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);

        txtTotalTime = new TextView(this);
        txtTotalTime.setText("0:00");
        txtTotalTime.setTextColor(Color.parseColor("#B3B3B3"));
        txtTotalTime.setTextSize(11);

        seekRow.addView(txtCurrentTime);
        seekRow.addView(seekBar);
        seekRow.addView(txtTotalTime);
        miniPlayerContainer.addView(seekRow);

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && player != null) {
                    player.seekTo(progress);
                    txtCurrentTime.setText(formatTime(progress));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        // Controls Row
        LinearLayout controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ctrlParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctrlParams.topMargin = dp(2);
        controlsRow.setLayoutParams(ctrlParams);

        btnShuffle = createControlButton(android.R.drawable.ic_menu_sort_by_size, Color.parseColor("#B3B3B3"), dp(36));
        btnPrev = createControlButton(android.R.drawable.ic_media_previous, Color.WHITE, dp(42));

        btnPlayPause = new ImageButton(this);
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        playParams.leftMargin = dp(16);
        playParams.rightMargin = dp(16);
        btnPlayPause.setLayoutParams(playParams);
        GradientDrawable playCircle = new GradientDrawable();
        playCircle.setShape(GradientDrawable.OVAL);
        playCircle.setColor(accentColor);
        btnPlayPause.setBackground(playCircle);
        btnPlayPause.setImageResource(android.R.drawable.ic_media_play);
        btnPlayPause.setColorFilter(Color.BLACK);

        btnNext = createControlButton(android.R.drawable.ic_media_next, Color.WHITE, dp(42));
        btnRepeat = createControlButton(android.R.drawable.ic_menu_rotate, Color.parseColor("#B3B3B3"), dp(36));

        controlsRow.addView(btnShuffle);
        controlsRow.addView(btnPrev);
        controlsRow.addView(btnPlayPause);
        controlsRow.addView(btnNext);
        controlsRow.addView(btnRepeat);
        miniPlayerContainer.addView(controlsRow);

        btnPlayPause.setOnClickListener(v -> togglePlayPause());
        btnNext.setOnClickListener(v -> playNext());
        btnPrev.setOnClickListener(v -> playPrevious());
        btnShuffle.setOnClickListener(v -> {
            isShuffle = !isShuffle;
            btnShuffle.setColorFilter(isShuffle ? accentColor : Color.parseColor("#B3B3B3"));
            Toast.makeText(this, isShuffle ? "Shuffle ON" : "Shuffle OFF", Toast.LENGTH_SHORT).show();
        });
        btnRepeat.setOnClickListener(v -> {
            isRepeat = !isRepeat;
            btnRepeat.setColorFilter(isRepeat ? accentColor : Color.parseColor("#B3B3B3"));
            Toast.makeText(this, isRepeat ? "Repeat ON" : "Repeat OFF", Toast.LENGTH_SHORT).show();
        });
    }

    private ImageButton createControlButton(int iconRes, int tint, int sizePx) {
        ImageButton btn = new ImageButton(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(sizePx, sizePx);
        params.leftMargin = dp(8);
        params.rightMargin = dp(8);
        btn.setLayoutParams(params);
        btn.setBackgroundColor(Color.TRANSPARENT);
        btn.setImageResource(iconRes);
        btn.setColorFilter(tint);
        return btn;
    }

    private void switchTab(int index) {
        currentTab = index;
        if (index != 0) {
            selectedArtistFilter = null;
        }
        updateTabStyles();

        View eqScroll = (View) eqContainer.getParent();
        View setScroll = (View) settingsContainer.getParent();

        recyclerView.setVisibility(View.GONE);
        eqScroll.setVisibility(View.GONE);
        setScroll.setVisibility(View.GONE);
        searchBox.setVisibility(index <= 2 ? View.VISIBLE : View.GONE);

        if (index == 0 || index == 2) {
            recyclerView.setVisibility(View.VISIBLE);
            recyclerView.setAdapter(songAdapter);
            refreshCurrentList();
        } else if (index == 1) {
            recyclerView.setVisibility(View.VISIBLE);
            recyclerView.setAdapter(artistAdapter);
            refreshArtistList();
        } else if (index == 3) {
            eqScroll.setVisibility(View.VISIBLE);
            buildEqualizerScreen();
        } else if (index == 4) {
            setScroll.setVisibility(View.VISIBLE);
            buildCustomizeScreen();
        }
    }

    private void updateTabStyles() {
        for (int i = 0; i < tabButtons.length; i++) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(20));
            if (i == currentTab) {
                bg.setColor(accentColor);
                tabButtons[i].setTextColor(Color.BLACK);
            } else {
                bg.setColor(Color.parseColor("#242424"));
                tabButtons[i].setTextColor(Color.WHITE);
            }
            tabButtons[i].setBackground(bg);
        }
    }

    private void buildEqualizerScreen() {
        eqContainer.removeAllViews();

        // Top Switch Row
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView eqTitle = new TextView(this);
        eqTitle.setText("Pro Audio Equalizer & DSP");
        eqTitle.setTextColor(Color.WHITE);
        eqTitle.setTextSize(18);
        eqTitle.setTypeface(null, Typeface.BOLD);
        eqTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch eqSwitch = new Switch(this);
        eqSwitch.setChecked(eqEnabled);
        eqSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            eqEnabled = isChecked;
            prefs.edit().putBoolean("eqEnabled", eqEnabled).apply();
            if (equalizer != null) equalizer.setEnabled(eqEnabled);
            if (bassBoost != null) bassBoost.setEnabled(eqEnabled);
            if (virtualizer != null) virtualizer.setEnabled(eqEnabled);
            if (loudnessEnhancer != null) loudnessEnhancer.setEnabled(eqEnabled);
        });

        topRow.addView(eqTitle);
        topRow.addView(eqSwitch);
        eqContainer.addView(topRow);

        if (equalizer == null) {
            setupAudioEffects(player.getAudioSessionId());
        }

        if (equalizer == null) {
            TextView msg = new TextView(this);
            msg.setText("Play any song first to activate the hardware DSP Equalizer.");
            msg.setTextColor(Color.parseColor("#B3B3B3"));
            msg.setPadding(0, dp(20), 0, 0);
            eqContainer.addView(msg);
            return;
        }

        // Built-in Hardware Presets Row
        HorizontalScrollView presetScroll = new HorizontalScrollView(this);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams psParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psParams.topMargin = dp(12);
        psParams.bottomMargin = dp(14);
        presetScroll.setLayoutParams(psParams);

        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        short numPresets = equalizer.getNumberOfPresets();
        for (short p = 0; p < numPresets; p++) {
            final short presetIdx = p;
            TextView pBtn = new TextView(this);
            pBtn.setText(equalizer.getPresetName(p));
            pBtn.setTextColor(Color.WHITE);
            pBtn.setTextSize(12);
            pBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
            GradientDrawable pBg = new GradientDrawable();
            pBg.setColor(Color.parseColor("#282828"));
            pBg.setCornerRadius(dp(14));
            pBtn.setBackground(pBg);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pp.rightMargin = dp(8);
            pBtn.setLayoutParams(pp);
            pBtn.setOnClickListener(v -> {
                equalizer.usePreset(presetIdx);
                short bands = equalizer.getNumberOfBands();
                SharedPreferences.Editor ed = prefs.edit();
                for (short b = 0; b < bands; b++) {
                    ed.putInt("eq_band_" + b, equalizer.getBandLevel(b));
                }
                ed.apply();
                buildEqualizerScreen();
                Toast.makeText(this, "Preset: " + equalizer.getPresetName(presetIdx), Toast.LENGTH_SHORT).show();
            });
            presetRow.addView(pBtn);
        }
        presetScroll.addView(presetRow);
        eqContainer.addView(presetScroll);

        // Frequency Bands
        short numBands = equalizer.getNumberOfBands();
        short[] range = equalizer.getBandLevelRange();
        final short minLevel = range[0];
        final short maxLevel = range[1];

        for (short i = 0; i < numBands; i++) {
            final short band = i;
            int freqHz = equalizer.getCenterFreq(band) / 1000;
            String freqLabel = freqHz >= 1000 ? (freqHz / 1000) + " kHz" : freqHz + " Hz";
            short currentLevel = equalizer.getBandLevel(band);

            LinearLayout bandRow = new LinearLayout(this);
            bandRow.setOrientation(LinearLayout.VERTICAL);
            bandRow.setPadding(0, dp(6), 0, dp(6));

            LinearLayout labelRow = new LinearLayout(this);
            labelRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView txtFreq = new TextView(this);
            txtFreq.setText(freqLabel);
            txtFreq.setTextColor(Color.WHITE);
            txtFreq.setTextSize(13);
            txtFreq.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView txtDb = new TextView(this);
            txtDb.setText((currentLevel / 100) + " dB");
            txtDb.setTextColor(accentColor);
            txtDb.setTextSize(13);

            labelRow.addView(txtFreq);
            labelRow.addView(txtDb);
            bandRow.addView(labelRow);

            SeekBar sb = new SeekBar(this);
            sb.setMax(maxLevel - minLevel);
            sb.setProgress(currentLevel - minLevel);
            sb.getProgressDrawable().setColorFilter(accentColor, PorterDuff.Mode.SRC_IN);
            sb.getThumb().setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);

            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && equalizer != null) {
                        short level = (short) (progress + minLevel);
                        equalizer.setBandLevel(band, level);
                        txtDb.setText((level / 100) + " dB");
                        prefs.edit().putInt("eq_band_" + band, level).apply();
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });

            bandRow.addView(sb);
            eqContainer.addView(bandRow);
        }

        // Preamp / Loudness Enhancer Slider
        addEffectSlider("Preamp / Loudness Boost", 1500, prefs.getInt("eq_preamp", 0), val -> {
            if (loudnessEnhancer != null) {
                loudnessEnhancer.setTargetGain(val);
                prefs.edit().putInt("eq_preamp", val).apply();
            }
        });

        // Bass Boost Slider
        addEffectSlider("Deep Bass Boost", 1000, prefs.getInt("eq_bass", 0), val -> {
            if (bassBoost != null && bassBoost.getStrengthSupported()) {
                bassBoost.setStrength((short) val);
                prefs.edit().putInt("eq_bass", val).apply();
            }
        });

        // 3D Virtualizer Slider
        addEffectSlider("3D Surround Virtualizer", 1000, prefs.getInt("eq_virt", 0), val -> {
            if (virtualizer != null && virtualizer.getStrengthSupported()) {
                virtualizer.setStrength((short) val);
                prefs.edit().putInt("eq_virt", val).apply();
            }
        });
    }

    interface SliderCallback {
        void onValueChanged(int value);
    }

    private void addEffectSlider(String label, int max, int initial, SliderCallback callback) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(4));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        TextView title = new TextView(this);
        title.setText(label);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView valTxt = new TextView(this);
        valTxt.setText((initial * 100 / max) + "%");
        valTxt.setTextColor(accentColor);
        valTxt.setTextSize(13);

        row.addView(title);
        row.addView(valTxt);
        box.addView(row);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgress(initial);
        sb.getProgressDrawable().setColorFilter(accentColor, PorterDuff.Mode.SRC_IN);
        sb.getThumb().setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    valTxt.setText((progress * 100 / max) + "%");
                    callback.onValueChanged(progress);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        box.addView(sb);
        eqContainer.addView(box);
    }

    private void buildCustomizeScreen() {
        settingsContainer.removeAllViews();

        TextView title = new TextView(this);
        title.setText("Full App Customization");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        settingsContainer.addView(title);

        // 1. Accent Color Picker
        TextView colorLabel = new TextView(this);
        colorLabel.setText("Theme Accent Color");
        colorLabel.setTextColor(Color.parseColor("#B3B3B3"));
        colorLabel.setTextSize(14);
        colorLabel.setPadding(0, dp(16), 0, dp(8));
        settingsContainer.addView(colorLabel);

        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] hexColors = {"#1DB954", "#FF0033", "#1E90FF", "#A855F7", "#F59E0B", "#EC4899"};
        for (String hex : hexColors) {
            final int c = Color.parseColor(hex);
            View circle = new View(this);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(40), dp(40));
            cp.rightMargin = dp(12);
            circle.setLayoutParams(cp);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(c);
            if (c == accentColor) {
                gd.setStroke(dp(3), Color.WHITE);
            }
            circle.setBackground(gd);
            circle.setOnClickListener(v -> {
                accentColor = c;
                prefs.edit().putInt("accentColor", accentColor).apply();
                applyThemeChanges();
                buildCustomizeScreen();
            });
            colorRow.addView(circle);
        }
        settingsContainer.addView(colorRow);

        // 2. AMOLED Pure Black Switch
        Switch amoledSwitch = new Switch(this);
        amoledSwitch.setText("AMOLED Pure Black Background (#000000)");
        amoledSwitch.setTextColor(Color.WHITE);
        amoledSwitch.setTextSize(14);
        amoledSwitch.setPadding(0, dp(18), 0, dp(10));
        amoledSwitch.setChecked(isAmoledBlack);
        amoledSwitch.setOnCheckedChangeListener((b, checked) -> {
            isAmoledBlack = checked;
            prefs.edit().putBoolean("isAmoledBlack", isAmoledBlack).apply();
            applyThemeChanges();
        });
        settingsContainer.addView(amoledSwitch);

        // 3. Multi-Artist Tag Separator Input
        TextView sepLabel = new TextView(this);
        sepLabel.setText("Multi-Artist Tag Separators (e.g. ,;&/)");
        sepLabel.setTextColor(Color.WHITE);
        sepLabel.setTextSize(14);
        sepLabel.setPadding(0, dp(16), 0, dp(6));
        settingsContainer.addView(sepLabel);

        final EditText sepInput = new EditText(this);
        sepInput.setText(artistSeparators);
        sepInput.setTextColor(Color.WHITE);
        sepInput.setBackgroundColor(Color.parseColor("#242424"));
        sepInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        settingsContainer.addView(sepInput);

        // 4. Folder Filter Input
        TextView folderLabel = new TextView(this);
        folderLabel.setText("Folder Filter (Leave blank for all, or type e.g. Music)");
        folderLabel.setTextColor(Color.WHITE);
        folderLabel.setTextSize(14);
        folderLabel.setPadding(0, dp(16), 0, dp(6));
        settingsContainer.addView(folderLabel);

        final EditText folderInput = new EditText(this);
        folderInput.setText(allowedFolderFilter);
        folderInput.setHint("e.g. Music or Download");
        folderInput.setHintTextColor(Color.parseColor("#777777"));
        folderInput.setTextColor(Color.WHITE);
        folderInput.setBackgroundColor(Color.parseColor("#242424"));
        folderInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        settingsContainer.addView(folderInput);

        // Apply Library Settings Button
        Button btnSaveLib = new Button(this);
        btnSaveLib.setText("Apply & Rescan Library");
        btnSaveLib.setTextColor(Color.BLACK);
        btnSaveLib.setTypeface(null, Typeface.BOLD);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(accentColor);
        btnBg.setCornerRadius(dp(22));
        btnSaveLib.setBackground(btnBg);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnParams.topMargin = dp(18);
        btnSaveLib.setLayoutParams(btnParams);

        btnSaveLib.setOnClickListener(v -> {
            artistSeparators = sepInput.getText().toString();
            allowedFolderFilter = folderInput.getText().toString().trim();
            prefs.edit()
                    .putString("artistSeparators", artistSeparators)
                    .putString("allowedFolderFilter", allowedFolderFilter)
                    .apply();
            loadLocalSongs();
            Toast.makeText(this, "Library updated!", Toast.LENGTH_SHORT).show();
        });
        settingsContainer.addView(btnSaveLib);
    }

    private void applyThemeChanges() {
        rootLayout.setBackgroundColor(getBgColor());
        headerLayout.setBackgroundColor(getBgColor());

        GradientDrawable playerBg = new GradientDrawable();
        playerBg.setColor(getCardColor());
        playerBg.setCornerRadii(new float[]{dp(16), dp(16), dp(16), dp(16), 0, 0, 0, 0});
        miniPlayerContainer.setBackground(playerBg);

        GradientDrawable playCircle = new GradientDrawable();
        playCircle.setShape(GradientDrawable.OVAL);
        playCircle.setColor(accentColor);
        btnPlayPause.setBackground(playCircle);

        seekBar.getProgressDrawable().setColorFilter(accentColor, PorterDuff.Mode.SRC_IN);
        txtAudioBadge.setTextColor(accentColor);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setStroke(dp(1), accentColor);
        badgeBg.setCornerRadius(dp(6));
        txtAudioBadge.setBackground(badgeBg);

        updateTabStyles();
        songAdapter.notifyDataSetChanged();
    }

    private void checkPermissionsAndLoad() {
        String permission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;

        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{permission}, PERMISSION_REQUEST_CODE);
        } else {
            loadLocalSongs();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            loadLocalSongs();
        } else {
            Toast.makeText(this, "Audio permission required", Toast.LENGTH_LONG).show();
        }
    }

    private List<String> splitArtistNames(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty() || raw.equalsIgnoreCase("<unknown>")) {
            result.add("Unknown Artist");
            return result;
        }
        String regex = "[" + java.util.regex.Pattern.quote(artistSeparators) + "]";
        String[] parts = raw.split(regex);
        for (String p : parts) {
            String clean = p.trim();
            if (!clean.isEmpty() && !result.contains(clean)) {
                result.add(clean);
            }
        }
        if (result.isEmpty()) result.add(raw.trim());
        return result;
    }

    private void loadLocalSongs() {
        allSongs.clear();
        ContentResolver resolver = getContentResolver();
        Uri uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        String sortOrder = MediaStore.Audio.Media.TITLE + " ASC";

        try (Cursor cursor = resolver.query(uri, null, selection, null, sortOrder)) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                int artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
                int albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM);
                int durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                int dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    String title = cursor.getString(titleCol);
                    String artist = cursor.getString(artistCol);
                    String album = cursor.getString(albumCol);
                    long duration = cursor.getLong(durCol);
                    String path = dataCol >= 0 ? cursor.getString(dataCol) : "";

                    if (duration > 5000) {
                        if (!allowedFolderFilter.isEmpty() && path != null &&
                                !path.toLowerCase(Locale.getDefault()).contains(allowedFolderFilter.toLowerCase(Locale.getDefault()))) {
                            continue;
                        }
                        Uri contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                        List<String> split = splitArtistNames(artist);
                        allSongs.add(new Song(id, title, artist == null ? "Unknown" : artist, split, album, path, duration, contentUri));
                    }
                }
            }
        }
        refreshCurrentList();
        refreshArtistList();
    }

    private void refreshCurrentList() {
        displayedSongs.clear();
        String q = searchBox.getText().toString().toLowerCase(Locale.getDefault()).trim();
        for (Song s : allSongs) {
            if (currentTab == 2 && !likedSongIds.contains(String.valueOf(s.id))) {
                continue;
            }
            if (selectedArtistFilter != null && !s.splitArtists.contains(selectedArtistFilter)) {
                continue;
            }
            if (!q.isEmpty()) {
                boolean matchTitle = s.title.toLowerCase(Locale.getDefault()).contains(q);
                boolean matchArtist = s.rawArtist.toLowerCase(Locale.getDefault()).contains(q);
                if (!matchTitle && !matchArtist) continue;
            }
            displayedSongs.add(s);
        }
        txtSongCount.setText("  " + displayedSongs.size() + " tracks");
        songAdapter.notifyDataSetChanged();
    }

    private void refreshArtistList() {
        Set<String> uniqueArtists = new HashSet<>();
        String q = searchBox.getText().toString().toLowerCase(Locale.getDefault()).trim();
        for (Song s : allSongs) {
            for (String a : s.splitArtists) {
                if (q.isEmpty() || a.toLowerCase(Locale.getDefault()).contains(q)) {
                    uniqueArtists.add(a);
                }
            }
        }
        artistList.clear();
        artistList.addAll(uniqueArtists);
        Collections.sort(artistList, String.CASE_INSENSITIVE_ORDER);
        artistAdapter.notifyDataSetChanged();
    }

    private void playSong(int index) {
        if (index < 0 || index >= displayedSongs.size()) return;
        currentIndex = index;
        Song song = displayedSongs.get(currentIndex);

        MediaItem mediaItem = MediaItem.fromUri(song.uri);
        player.setMediaItem(mediaItem);
        player.prepare();
        player.play();

        miniTitle.setText(song.title);
        miniArtist.setText(TextUtils.join(" • ", song.splitArtists));
        updateLikeButtonUI(song);

        Bitmap art = getAlbumArt(song.uri);
        if (art != null) {
            miniArt.setImageBitmap(art);
        } else {
            miniArt.setImageResource(R.drawable.ic_launcher);
        }
        songAdapter.notifyDataSetChanged();
    }

    private void toggleLikeCurrentSong() {
        if (currentIndex < 0 || currentIndex >= displayedSongs.size()) return;
        Song song = displayedSongs.get(currentIndex);
        String idStr = String.valueOf(song.id);
        if (likedSongIds.contains(idStr)) {
            likedSongIds.remove(idStr);
            Toast.makeText(this, "Removed from Liked", Toast.LENGTH_SHORT).show();
        } else {
            likedSongIds.add(idStr);
            Toast.makeText(this, "Added to Liked", Toast.LENGTH_SHORT).show();
        }
        saveLikedSongs();
        updateLikeButtonUI(song);
        if (currentTab == 2) refreshCurrentList();
    }

    private void updateLikeButtonUI(Song song) {
        boolean liked = likedSongIds.contains(String.valueOf(song.id));
        btnLikeCurrent.setImageResource(liked ? android.R.drawable.btn_star_big_on : android.R.drawable.btn_star_big_off);
        btnLikeCurrent.setColorFilter(liked ? accentColor : Color.parseColor("#B3B3B3"));
    }

    private void togglePlayPause() {
        if (displayedSongs.isEmpty()) return;
        if (currentIndex == -1) {
            playSong(0);
            return;
        }
        if (player.isPlaying()) {
            player.pause();
        } else {
            player.play();
        }
    }

    private void playNext() {
        if (displayedSongs.isEmpty()) return;
        if (isShuffle) {
            playSong((int) (Math.random() * displayedSongs.size()));
        } else {
            playSong((currentIndex + 1) % displayedSongs.size());
        }
    }

    private void playPrevious() {
        if (displayedSongs.isEmpty()) return;
        playSong((currentIndex - 1 + displayedSongs.size()) % displayedSongs.size());
    }

    private Bitmap getAlbumArt(Uri uri) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(this, uri);
            byte[] data = mmr.getEmbeddedPicture();
            if (data != null) return BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Exception ignored) {
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
        return null;
    }

    private String formatTime(long ms) {
        long totalSeconds = ms / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(updateSeekRunnable);
        if (equalizer != null) equalizer.release();
        if (bassBoost != null) bassBoost.release();
        if (virtualizer != null) virtualizer.release();
        if (loudnessEnhancer != null) loudnessEnhancer.release();
        if (player != null) player.release();
    }

    class SongAdapter extends RecyclerView.Adapter<SongAdapter.ViewHolder> {
        class ViewHolder extends RecyclerView.ViewHolder {
            TextView title, artist, duration;
            ViewHolder(View itemView, TextView title, TextView artist, TextView duration) {
                super(itemView);
                this.title = title;
                this.artist = artist;
                this.duration = duration;
            }
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout textCol = new LinearLayout(parent.getContext());
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView title = new TextView(parent.getContext());
            title.setTextSize(15);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);

            TextView artist = new TextView(parent.getContext());
            artist.setTextSize(12);
            artist.setTextColor(Color.parseColor("#B3B3B3"));
            artist.setSingleLine(true);
            artist.setEllipsize(TextUtils.TruncateAt.END);

            textCol.addView(title);
            textCol.addView(artist);

            TextView duration = new TextView(parent.getContext());
            duration.setTextSize(12);
            duration.setTextColor(Color.parseColor("#8E8E8E"));
            duration.setPadding(dp(8), 0, 0, 0);

            row.addView(textCol);
            row.addView(duration);
            return new ViewHolder(row, title, artist, duration);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Song song = displayedSongs.get(position);
            holder.title.setText(song.title);
            holder.artist.setText(TextUtils.join(", ", song.splitArtists));
            holder.duration.setText(formatTime(song.duration));

            boolean isCurrent = (position == currentIndex);
            holder.title.setTextColor(isCurrent ? accentColor : Color.WHITE);
            holder.title.setTypeface(null, isCurrent ? Typeface.BOLD : Typeface.NORMAL);
            holder.itemView.setOnClickListener(v -> playSong(position));
        }

        @Override
        public int getItemCount() {
            return displayedSongs.size();
        }
    }

    class ArtistAdapter extends RecyclerView.Adapter<ArtistAdapter.ViewHolder> {
        class ViewHolder extends RecyclerView.ViewHolder {
            TextView name, count;
            ViewHolder(View itemView, TextView name, TextView count) {
                super(itemView);
                this.name = name;
                this.count = count;
            }
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView name = new TextView(parent.getContext());
            name.setTextSize(16);
            name.setTextColor(Color.WHITE);
            name.setTypeface(null, Typeface.BOLD);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView count = new TextView(parent.getContext());
            count.setTextSize(12);
            count.setTextColor(accentColor);

            row.addView(name);
            row.addView(count);
            return new ViewHolder(row, name, count);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            String artist = artistList.get(position);
            int trackCount = 0;
            for (Song s : allSongs) {
                if (s.splitArtists.contains(artist)) trackCount++;
            }
            holder.name.setText(artist);
            holder.count.setText(trackCount + " tracks");
            holder.itemView.setOnClickListener(v -> {
                selectedArtistFilter = artist;
                currentTab = 0;
                updateTabStyles();
                recyclerView.setAdapter(songAdapter);
                refreshCurrentList();
                Toast.makeText(MainActivity.this, "Showing: " + artist, Toast.LENGTH_SHORT).show();
            });
        }

        @Override
        public int getItemCount() {
            return artistList.size();
        }
    }
}
