package com.ondaradio.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Busca local de perfiles OPRA; la base se descarga una vez y queda en almacenamiento privado. */
public class OpraProfilesActivity extends Activity {
    private static final String DATABASE_URL = "https://opra.roonlabs.net/database_v1.jsonl";
    private static final String GITHUB_RAW_URL = "https://raw.githubusercontent.com/opra-project/OPRA/main/dist/database_v1.jsonl";
    private static final String REPOSITORY_URL = "https://github.com/opra-project/OPRA";
    private static final String LOGO_URL =
            "https://raw.githubusercontent.com/opra-project/OPRA/main/images/repository_header_logo.png";

    private EditText query;
    private TextView status;
    private LinearLayout results;
    private Button searchButton, updateButton;

    private static final class Product {
        final String name, vendorId;
        Product(String name, String vendorId) { this.name=name; this.vendorId=vendorId; }
    }

    private static final class Profile {
        final String productName, vendorName, author, details, profileId;
        final JSONObject config;
        Profile(String productName, String vendorName, String author, String details,
                String profileId, JSONObject config) {
            this.productName=productName; this.vendorName=vendorName; this.author=author;
            this.details=details; this.profileId=profileId; this.config=config;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(10), dp(14), dp(14));
        root.setBackgroundColor(Color.rgb(11,10,20));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹");
        back.setTextSize(28);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("Perfiles OPRA", 22, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0,-2,1f);
        titleLp.leftMargin=dp(8);
        header.addView(title,titleLp);
        Button repo = button("GitHub ↗");
        repo.setOnClickListener(v -> openRepository());
        header.addView(repo);
        root.addView(header);

        ImageView logo = new ImageView(this);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(logo, new LinearLayout.LayoutParams(-1, dp(62)));
        loadLogo(logo);

        TextView attribution = text(
                "OPRA reúne perfiles de ecualización de auriculares creados por la comunidad. "
                + "Datos CC BY-SA 4.0. Cada perfil conserva el nombre de su autor y su referencia.",
                12, false);
        attribution.setTextColor(Color.rgb(170,165,190));
        root.addView(attribution);

        query = new EditText(this);
        query.setSingleLine(true);
        query.setTextColor(Color.WHITE);
        query.setHintTextColor(Color.rgb(130,125,150));
        query.setHint("Buscar marca o modelo: Sony, WH-1000XM4…");
        query.setTextSize(15);
        root.addView(query, new LinearLayout.LayoutParams(-1, dp(50)));

        LinearLayout actions = new LinearLayout(this);
        searchButton = button("Buscar");
        searchButton.setOnClickListener(v -> search(false));
        actions.addView(searchButton, new LinearLayout.LayoutParams(0,dp(46),1f));
        updateButton = button("Actualizar base");
        updateButton.setOnClickListener(v -> search(true));
        LinearLayout.LayoutParams updateLp = new LinearLayout.LayoutParams(0,dp(46),1f);
        updateLp.leftMargin=dp(8);
        actions.addView(updateButton,updateLp);
        root.addView(actions);

        status = text("La base se descarga solo cuando la solicitas (aprox. 13 MB). "
                + "Después queda guardada para búsquedas sin conexión.", 12, false);
        status.setTextColor(Color.rgb(170,165,190));
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        setContentView(root);
    }

    private void search(boolean forceUpdate) {
        String text = query.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this,"Escribe una marca o modelo.",Toast.LENGTH_SHORT).show();
            return;
        }
        setBusy(true, forceUpdate ? "Actualizando la base OPRA…" : "Buscando perfiles…");
        new Thread(() -> {
            try {
                File database = catalogFile();
                if (forceUpdate || !database.isFile() || database.length() < 10000) {
                    runOnUiThread(() -> status.setText("Descargando la base OPRA (~13 MB)…"));
                    downloadDatabase(database);
                }
                ArrayList<Profile> matches = findProfiles(database,text);
                runOnUiThread(() -> showResults(matches,text));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("No se pudo cargar OPRA: " + e.getMessage());
                    setBusy(false,null);
                });
            }
        },"opra-search").start();
    }

    private File catalogFile() throws Exception {
        File directory = new File(getFilesDir(),"opra");
        if (!directory.exists() && !directory.mkdirs()) throw new Exception("No se pudo crear la caché local.");
        return new File(directory,"database_v1.jsonl");
    }

    private void downloadDatabase(File destination) throws Exception {
        Exception mirrorFailure;
        try {
            downloadFromUrl(DATABASE_URL, destination);
            return;
        } catch (Exception e) {
            mirrorFailure = e;
        }
        try {
            // Respaldo excepcional: solo si el espejo recomendado no responde.
            downloadFromUrl(GITHUB_RAW_URL, destination);
        } catch (Exception fallbackFailure) {
            throw new Exception("Espejo OPRA: " + mirrorFailure.getMessage()
                    + " · respaldo GitHub: " + fallbackFailure.getMessage(), fallbackFailure);
        }
    }

    private void downloadFromUrl(String sourceUrl, File destination) throws Exception {
        File temp = new File(destination.getParentFile(),"database_v1.jsonl.part");
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(sourceUrl).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(45000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent","OndaRadio/1.0 (OPRA profile browser)");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + " desde " + sourceUrl);
            long declared = connection.getContentLength();
            if (declared > 50L * 1024L * 1024L) throw new Exception("La base supera el límite de seguridad de 50 MB.");
            long written = 0;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(temp)) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count=input.read(buffer))!=-1) {
                    written += count;
                    if (written > 50L * 1024L * 1024L) throw new Exception("La descarga superó 50 MB.");
                    output.write(buffer,0,count);
                }
                output.getFD().sync();
            }
            if (written < 10000) throw new Exception("La respuesta no parece una base OPRA válida.");
            try (BufferedReader validation = new BufferedReader(new InputStreamReader(
                    new java.io.FileInputStream(temp), StandardCharsets.UTF_8))) {
                String firstLine = validation.readLine();
                JSONObject firstEntry = new JSONObject(firstLine == null ? "{}" : firstLine);
                if (!firstEntry.has("type") || !firstEntry.has("data"))
                    throw new Exception("El archivo descargado no tiene el formato JSONL de OPRA.");
            }
            File backup = new File(destination.getParentFile(),"database_v1.jsonl.bak");
            if (backup.exists()) backup.delete();
            boolean hadOld = destination.exists();
            if (hadOld && !destination.renameTo(backup))
                throw new Exception("No se pudo proteger la base OPRA anterior.");
            if (!temp.renameTo(destination)) {
                if (hadOld) backup.renameTo(destination);
                throw new Exception("No se pudo guardar la base descargada.");
            }
            if (backup.exists()) backup.delete();
            getSharedPreferences("ondaradio",MODE_PRIVATE).edit()
                    .putLong("opra_catalog_updated",System.currentTimeMillis()).apply();
        } finally {
            if (connection != null) connection.disconnect();
            if (temp.exists()) temp.delete();
        }
    }

    private ArrayList<Profile> findProfiles(File database, String search) throws Exception {
        String[] terms = normalizeSearch(search).split("\\s+");
        Map<String,String> vendors = new HashMap<>();
        Map<String,Product> products = new HashMap<>();

        // Primera pasada: crear índices de marca y modelo.
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream(database),StandardCharsets.UTF_8))) {
            String line;
            while ((line=reader.readLine())!=null) {
                if (line.trim().isEmpty()) continue;
                JSONObject entry = new JSONObject(line);
                String type = entry.optString("type","");
                String id = entry.optString("id","");
                JSONObject data = entry.optJSONObject("data");
                if (data == null) continue;
                if ("vendor".equals(type)) vendors.put(id,data.optString("name",id));
                else if ("product".equals(type)) products.put(id,
                        new Product(data.optString("name",id),data.optString("vendor_id","")));
            }
        }

        ArrayList<Profile> found = new ArrayList<>();
        // Segunda pasada: enlazar cada EQ con su fabricante y producto.
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream(database),StandardCharsets.UTF_8))) {
            String line;
            while ((line=reader.readLine())!=null && found.size()<100) {
                if (line.trim().isEmpty()) continue;
                JSONObject entry = new JSONObject(line);
                if (!"eq".equals(entry.optString("type",""))) continue;
                JSONObject data = entry.optJSONObject("data");
                if (data == null) continue;
                String productId = data.optString("product_id","");
                Product product = products.get(productId);
                if (product == null) continue;
                String vendorName = vendors.containsKey(product.vendorId) ? vendors.get(product.vendorId) : product.vendorId;
                String haystack = normalizeSearch(vendorName+" "+product.name+" "+productId);
                boolean matches = true;
                for (String term : terms) if (!haystack.contains(term)) { matches=false; break; }
                if (!matches) continue;

                JSONObject parameters = data.optJSONObject("parameters");
                if (parameters == null) continue;
                JSONObject config = toParametricConfig(entry,data,parameters,
                        vendorName,product.name,productId);
                found.add(new Profile(product.name,vendorName,
                        data.optString("author","Autor desconocido"),
                        data.optString("details",""),entry.optString("id",""),config));
            }
        }
        return found;
    }

    private String normalizeSearch(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
    }

    private JSONObject toParametricConfig(JSONObject entry, JSONObject data, JSONObject parameters,
                                          String vendorName, String productName, String productId)
            throws Exception {
        JSONObject config = new JSONObject();
        config.put("enabled",true);
        config.put("preampDb",parameters.optDouble("gain_db",0));
        config.put("author",data.optString("author","Autor desconocido"));
        config.put("details",data.optString("details",""));
        config.put("sourceLink",data.optString("link",""));
        config.put("productId",productId);
        config.put("productName",productName);
        config.put("vendorName",vendorName);
        config.put("opraProfileId",entry.optString("id",""));

        JSONArray sourceBands = parameters.optJSONArray("bands");
        JSONArray bands = new JSONArray();
        if (sourceBands != null) {
            for (int i=0;i<sourceBands.length() && i<16;i++) {
                JSONObject source = sourceBands.optJSONObject(i);
                if (source == null) continue;
                JSONObject band = new JSONObject();
                band.put("type",source.optString("type",ParametricEqAudioProcessor.PEAK));
                band.put("frequencyHz",source.optDouble("frequency",1000));
                band.put("gainDb",source.optDouble("gain_db",0));
                band.put("q",source.optDouble("q",0.707));
                band.put("slope",source.optDouble("slope",12));
                bands.put(band);
            }
        }
        config.put("bands",bands);
        return config;
    }

    private void showResults(ArrayList<Profile> matches,String search) {
        results.removeAllViews();
        if (matches.isEmpty()) {
            status.setText("No encontré perfiles para «"+search+"». Prueba con solo la marca o el modelo.");
        } else {
            status.setText(matches.size()+" perfiles encontrados. Toca uno para aplicarlo.");
            for (Profile profile : matches) {
                String label = profile.vendorName+" "+profile.productName
                        + "\n"+profile.author
                        +(profile.details.isEmpty() ? "" : " · "+profile.details);
                Button item = button(label);
                item.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
                item.setMinHeight(dp(70));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
                lp.topMargin=dp(6);
                item.setLayoutParams(lp);
                item.setOnClickListener(v -> applyProfile(profile));
                results.addView(item);
            }
        }
        setBusy(false,null);
    }

    private void applyProfile(Profile profile) {
        try {
            String json = profile.config.toString();
            getSharedPreferences("ondaradio",MODE_PRIVATE).edit()
                    .putString("eq_parametric",json).apply();
            Intent service = new Intent(this,PlaybackService.class);
            service.setAction(PlaybackService.ACTION_SET_PARAM_EQ);
            service.putExtra(PlaybackService.EXTRA_PARAM_EQ_JSON,json);
            startService(service);
            Toast.makeText(this,"Aplicado: "+profile.vendorName+" "+profile.productName,
                    Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception e) {
            Toast.makeText(this,"No se pudo aplicar el perfil.",Toast.LENGTH_LONG).show();
        }
    }

    private void loadLogo(ImageView image) {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection)new URL(LOGO_URL).openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setRequestProperty("User-Agent","OndaRadio/1.0");
                Bitmap bitmap;
                try (InputStream in=connection.getInputStream()) { bitmap=BitmapFactory.decodeStream(in); }
                if (bitmap!=null) runOnUiThread(() -> image.setImageBitmap(bitmap));
            } catch (Exception ignored) {
            } finally {
                if (connection!=null) connection.disconnect();
            }
        },"opra-logo").start();
    }

    private void openRepository() {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(REPOSITORY_URL))); }
        catch (Exception ignored) {}
    }

    private void setBusy(boolean busy,String message) {
        searchButton.setEnabled(!busy);
        updateButton.setEnabled(!busy);
        if (message!=null) status.setText(message);
    }

    private Button button(String label) {
        Button b=new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(45,42,62));
        return b;
    }

    private TextView text(String value,int size,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        return t;
    }

    private int dp(float value) {
        return (int)(value*getResources().getDisplayMetrics().density+0.5f);
    }
}
