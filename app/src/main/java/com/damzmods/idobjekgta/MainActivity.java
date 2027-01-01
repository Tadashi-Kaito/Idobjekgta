package com.damzmods.damzidobjeksa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import android.util.LruCache;

public class MainActivity extends Activity {
    private static final int BG = Color.rgb(15, 18, 26);
    private static final int PANEL = Color.rgb(25, 30, 41);
    private static final int PANEL_2 = Color.rgb(34, 41, 55);
    private static final int ACCENT = Color.rgb(92, 166, 255);
    private static final int MUTED = Color.rgb(157, 169, 188);
    private static final int TEXT = Color.rgb(239, 243, 250);

    private final List<Model> allModels = new ArrayList<>();
    private final List<Model> visibleModels = new ArrayList<>();
    private final Set<String> categories = new LinkedHashSet<>();
    private final LruCache<Integer, Bitmap> atlasCache =
            new LruCache<Integer, Bitmap>(18 * 1024) {
                @Override protected int sizeOf(Integer key, Bitmap value) {
                    return value.getByteCount() / 1024;
                }
            };
    private final LruCache<String, Bitmap> tileCache =
            new LruCache<String, Bitmap>(6 * 1024) {
                @Override protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount() / 1024;
                }
            };

    private SharedPreferences prefs;
    private GridView grid;
    private TextView countText;
    private EditText searchBox;
    private Spinner categorySpinner;
    private GridAdapter adapter;
    private String selectedCategory = "Semua kategori";
    private String query = "";
    private int sourceFilter = 0; // 0 all, 1 GTA SA, 2 SA-MP, 3 favorites
    private List<String> categoryItems = new ArrayList<>();

    private static class Model {
        int id;
        String name;
        String category;
        String source;
        int atlas;
        int slot;
        boolean samp;
        boolean lod;
        boolean hasPreview;
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        prefs = getSharedPreferences("damz_object_id", MODE_PRIVATE);
        loadCatalog();
        buildUi();
        applyFilters();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable shape(int color, int radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(dp(1), strokeColor);
        return d;
    }

    private TextView label(String value, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private void loadCatalog() {
        categories.add("Semua kategori");
        try {
            InputStream in = getAssets().open("catalog.json");
            byte[] bytes = new byte[in.available()];
            int read = in.read(bytes);
            in.close();
            JSONArray array = new JSONArray(new String(bytes, 0, read, "UTF-8"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                Model m = new Model();
                m.id = o.optInt("id");
                m.name = o.optString("name", "model_" + m.id);
                m.category = o.optString("category", "Lainnya");
                m.source = o.optString("source", "GTA SA");
                m.atlas = o.optInt("atlas", -1);
                m.slot = o.optInt("slot", -1);
                m.samp = o.optBoolean("samp", false);
                m.lod = o.optBoolean("lod", false);
                m.hasPreview = o.optBoolean("hasPreview", false);
                allModels.add(m);
                categories.add(m.category);
            }
            Collections.sort(allModels, new Comparator<Model>() {
                @Override public int compare(Model a, Model b) {
                    return Integer.compare(a.id, b.id);
                }
            });
        } catch (Exception e) {
            Toast.makeText(this, "Katalog belum tersedia: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(14), dp(10), dp(14), dp(6));

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("DAMZ ID OBJEK SA", 20, TEXT, true);
        TextView subtitle = label("Katalog objek GTA San Andreas • SA-MP", 11, MUTED, false);
        titleBlock.addView(title);
        titleBlock.addView(subtitle);
        heading.addView(titleBlock, new LinearLayout.LayoutParams(0, -2, 1));
        TextView offline = label("OFFLINE", 10, Color.rgb(126, 226, 172), true);
        offline.setPadding(dp(10), dp(6), dp(10), dp(6));
        offline.setBackground(shape(Color.rgb(24, 55, 47), 20, Color.rgb(36, 99, 78)));
        heading.addView(offline);
        root.addView(heading);

        searchBox = new EditText(this);
        searchBox.setSingleLine(true);
        searchBox.setTextSize(14);
        searchBox.setTextColor(TEXT);
        searchBox.setHintTextColor(MUTED);
        searchBox.setHint("Cari ID atau nama model objek...");
        searchBox.setPadding(dp(14), dp(8), dp(14), dp(8));
        searchBox.setBackground(shape(PANEL, 12, Color.rgb(54, 65, 83)));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(48));
        searchParams.topMargin = dp(14);
        root.addView(searchBox, searchParams);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int count) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilters();
            }
            @Override public void afterTextChanged(Editable e) {}
        });

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(0, dp(11), 0, dp(8));
        addTab(tabs, "SEMUA", 0);
        addTab(tabs, "GTA SA", 1);
        addTab(tabs, "SA-MP", 2);
        addTab(tabs, "FAVORIT", 3);
        root.addView(tabs);

        categorySpinner = new Spinner(this);
        categoryItems = new ArrayList<>(categories);
        Collections.sort(categoryItems);\n        categoryItems.remove("Semua kategori");\n        categoryItems.add(0, "Semua kategori");
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, categoryItems);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        categorySpinner.setAdapter(spinnerAdapter);
        categorySpinner.setBackground(shape(PANEL, 10, Color.rgb(54, 65, 83)));
        categorySpinner.setPadding(dp(8), 0, dp(8), 0);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, dp(42));
        sp.bottomMargin = dp(7);
        root.addView(categorySpinner, sp);
        categorySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                selectedCategory = categoryItems.get(pos);
                applyFilters();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        countText = label("Memuat katalog...", 11, MUTED, false);
        countText.setPadding(dp(2), dp(4), 0, dp(7));
        root.addView(countText);

        grid = new GridView(this);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(dp(9));
        grid.setVerticalSpacing(dp(9));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setSelector(android.R.color.transparent);
        grid.setClipToPadding(false);
        adapter = new GridAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> showDetails(visibleModels.get(position)));
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView footer = label("Semua data & preview tersimpan di perangkat • Tanpa internet", 10, MUTED, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(7), 0, dp(2));
        root.addView(footer);
        setContentView(root);
    }

    private void addTab(LinearLayout tabs, String text, int filter) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(10);
        b.setAllCaps(false);
        b.setPadding(dp(7), 0, dp(7), 0);
        b.setTextColor(filter == sourceFilter ? Color.WHITE : MUTED);
        b.setBackground(shape(filter == sourceFilter ? Color.rgb(47, 103, 178) : PANEL, 9, 0));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(36), 1);
        p.setMargins(0, 0, dp(5), 0);
        tabs.addView(b, p);
        b.setOnClickListener(v -> {
            sourceFilter = filter;
            for (int i = 0; i < tabs.getChildCount(); i++) {
                View child = tabs.getChildAt(i);
                if (child instanceof Button) {
                    Button btn = (Button) child;
                    int f = i;
                    btn.setTextColor(f == sourceFilter ? Color.WHITE : MUTED);
                    btn.setBackground(shape(f == sourceFilter ? Color.rgb(47, 103, 178) : PANEL, 9, 0));
                }
            }
            applyFilters();
        });
    }

    private void applyFilters() {
        visibleModels.clear();
        Set<String> favorites = prefs == null
                ? new HashSet<String>() : prefs.getStringSet("favorites", new HashSet<String>());
        for (Model m : allModels) {
            if (sourceFilter == 1 && m.samp) continue;
            if (sourceFilter == 2 && !m.samp) continue;
            if (sourceFilter == 3 && !favorites.contains(String.valueOf(m.id))) continue;
            if (!"Semua kategori".equals(selectedCategory) && !selectedCategory.equals(m.category)) continue;
            if (!query.isEmpty()) {
                String hay = (m.id + " " + m.name + " " + m.category).toLowerCase(Locale.ROOT);
                if (!hay.contains(query)) continue;
            }
            visibleModels.add(m);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        if (countText != null) {
            String suffix = sourceFilter == 1 ? " • GTA SA" :
                    sourceFilter == 2 ? " • SA-MP" : sourceFilter == 3 ? " • Favorit" : "";
            countText.setText(String.format(Locale.US, "%,d model ditemukan%s", visibleModels.size(), suffix));
        }
    }

    private Bitmap getTile(Model m) {
        if (m.atlas < 0 || m.slot < 0) return null;
        String key = m.atlas + ":" + m.slot;
        Bitmap cached = tileCache.get(key);
        if (cached != null) return cached;
        try {
            Bitmap atlas = atlasCache.get(m.atlas);
            if (atlas == null) {
                InputStream in = getAssets().open(String.format(Locale.US, "previews/atlas_%03d.webp", m.atlas));
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.RGB_565;
                atlas = BitmapFactory.decodeStream(in, null, options);
                in.close();
                if (atlas != null) atlasCache.put(m.atlas, atlas);
            }
            if (atlas == null) return null;
            int tile = 80;
            int x = (m.slot % 8) * tile;
            int y = (m.slot / 8) * tile;
            if (x + tile > atlas.getWidth() || y + tile > atlas.getHeight()) return null;
            Bitmap crop = Bitmap.createBitmap(atlas, x, y, tile, tile);
            tileCache.put(key, crop);
            return crop;
        } catch (Exception e) {
            return null;
        }
    }

    private class GridAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleModels.size(); }
        @Override public Object getItem(int position) { return visibleModels.get(position); }
        @Override public long getItemId(int position) { return visibleModels.get(position).id; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Model m = visibleModels.get(position);
            LinearLayout card;
            ImageView image;
            TextView idView;
            TextView nameView;
            TextView categoryView;
            if (convertView == null) {
                card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(8), dp(8), dp(8), dp(9));
                card.setBackground(shape(PANEL, 12, Color.rgb(43, 51, 66)));
                image = new ImageView(MainActivity.this);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                image.setBackground(shape(Color.rgb(19, 23, 32), 8, 0));
                card.addView(image, new LinearLayout.LayoutParams(-1, dp(112)));
                idView = label("", 11, ACCENT, true);
                LinearLayout.LayoutParams idp = new LinearLayout.LayoutParams(-1, -2);
                idp.topMargin = dp(8);
                card.addView(idView, idp);
                nameView = label("", 12, TEXT, true);
                nameView.setMaxLines(2);
                card.addView(nameView);
                categoryView = label("", 10, MUTED, false);
                categoryView.setSingleLine(true);
                card.addView(categoryView);
                card.setTag(new ViewHolder(image, idView, nameView, categoryView));
            } else {
                card = (LinearLayout) convertView;
            }
            ViewHolder h = (ViewHolder) card.getTag();
            Bitmap bmp = getTile(m);
            if (bmp != null) h.image.setImageBitmap(bmp);
            else h.image.setImageDrawable(null);
            h.id.setText("ID " + m.id + (m.lod ? " • LOD" : ""));
            h.name.setText(m.name);
            h.category.setText((m.samp ? "SA-MP" : "GTA SA") + "  •  " + m.category);
            return card;
        }
    }

    private static class ViewHolder {
        ImageView image;
        TextView id, name, category;
        ViewHolder(ImageView i, TextView idView, TextView n, TextView c) {
            image = i; id = idView; name = n; category = c;
        }
    }

    private void showDetails(Model m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(12));
        box.setBackgroundColor(PANEL);
        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackground(shape(Color.rgb(19, 23, 32), 10, 0));
        Bitmap bmp = getTile(m);
        if (bmp != null) preview.setImageBitmap(bmp);
        box.addView(preview, new LinearLayout.LayoutParams(-1, dp(190)));
        TextView details = label(
                "ID MODEL  " + m.id + "\n" +
                "NAMA  " + m.name + "\n" +
                "KATEGORI  " + m.category + "\n" +
                "SUMBER  " + (m.samp ? "SA-MP" : "GTA San Andreas") +
                (m.lod ? "\nTIPE  Low-detail / LOD" : ""),
                13, TEXT, false);
        details.setPadding(0, dp(14), 0, dp(4));
        box.addView(details);
        new AlertDialog.Builder(this)
                .setTitle("Detail objek")
                .setView(box)
                .setNeutralButton("SALIN ID", (d, w) -> copyText(String.valueOf(m.id), "ID disalin"))
                .setPositiveButton("SALIN CREATEOBJECT", (d, w) -> copyText(
                        "CreateObject(" + m.id + ", 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);", "Kode disalin"))
                .setNegativeButton(isFavorite(m.id) ? "HAPUS FAVORIT" : "FAVORIT",
                        (d, w) -> toggleFavorite(m.id))
                .show();
    }

    private boolean isFavorite(int id) {
        return prefs.getStringSet("favorites", new HashSet<String>()).contains(String.valueOf(id));
    }

    private void toggleFavorite(int id) {
        Set<String> items = new HashSet<>(prefs.getStringSet("favorites", new HashSet<String>()));
        String key = String.valueOf(id);
        if (items.contains(key)) items.remove(key); else items.add(key);
        prefs.edit().putStringSet("favorites", items).apply();
        applyFilters();
        Toast.makeText(this, items.contains(key) ? "Ditambahkan ke favorit" : "Dihapus dari favorit", Toast.LENGTH_SHORT).show();
    }

    private void copyText(String value, String message) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("GTA Object", value));
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
