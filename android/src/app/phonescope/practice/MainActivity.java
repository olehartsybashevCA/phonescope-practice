package app.phonescope.practice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsetsController;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLException;

/**
 * Dummy app for practicing with Wiresay: each button sends its own request and honestly shows the result.
 * Data comes from the public test APIs dummyjson.com and httpbin.org, and from the app's own GraphQL server
 * (the server/ folder of this repository).
 *
 * It also gives Wiresay's other features something to find. Bugs left in on purpose (see README):
 * analytics events with a typo, a missing parameter and a duplicate; list titles invisible in dark mode;
 * buttons that clip text with a large font; one label not translated into Russian; GraphQL answers whose
 * "errors" are never read.
 */
public final class MainActivity extends Activity {
    private static final String TAG = "WiresayPractice";
    private static final String API = "https://dummyjson.com";
    private static final String BIN = "httpbin.org";
    /** The orders backend is not written yet: the .test domain never resolves, so only a Wiresay stub answers. */
    private static final String ORDERS = "https://api.demo-shop.test/v1/orders";
    /** One address for every GraphQL request: what is asked is in the body, not in the URL. */
    private static final String GRAPHQL = "https://practice.wiresay.com/graphql";
    private static final int TIMEOUT_MS = 15_000;
    /** Analytics go to Mixpanel's public ingestion API with a made-up project token: Wiresay reads the events. */
    private static final String MIXPANEL = "https://api.mixpanel.com/track";
    private static final String NOTIFY_CHANNEL = "orders";

    private final ExecutorService io = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Item> items = new ArrayList<>();

    private ProgressBar progress;
    private TextView status;
    private Button retry;
    private ItemAdapter adapter;
    private TextView empty;
    private Runnable lastAction;
    private String token;
    private String username = "emilys";
    private String password = "emilyspass";
    private SharedPreferences prefs;
    private String deviceId;
    private boolean jank;
    private boolean ordersNotified;

    // ---------- Screen ----------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("demo", MODE_PRIVATE);
        deviceId = prefs.getString("device_id", null);
        if (deviceId == null) {
            deviceId = UUID.randomUUID().toString();
            prefs.edit().putString("device_id", deviceId).apply();
        }
        // "Slow start": heavy work on the main thread before the first frame, for Wiresay's launch time
        if (prefs.getBoolean("slow_start", false)) SystemClock.sleep(1500);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(8), dp(12), 0);

        TextView title = new TextView(this);
        title.setText("Wiresay Practice");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        addButton(grid, tr("Products"), this::products);
        addButton(grid, tr("Search"), this::search);
        addButton(grid, tr("Login"), this::askLogin);
        addButton(grid, tr("Profile"), this::profile);
        addButton(grid, tr("Checkout"), this::checkout);
        addButton(grid, "HTTP (plain)", this::plainHttp);
        addButton(grid, tr("Image"), this::image);
        addButton(grid, tr("Error 500"), () -> raw("GET", "https://" + BIN + "/status/500", null, "Error 500"));
        addButton(grid, tr("Slow 5s"), () -> raw("GET", "https://" + BIN + "/delay/5", null, "Slow 5s"));
        addButton(grid, tr("Burst ×10"), this::burst);
        addButton(grid, tr("Log error"), this::logError);
        addButton(grid, tr("Crash"), this::crash);
        addButton(grid, tr("Card (leak)"), () -> details(true));
        addButton(grid, tr("Card (no leak)"), () -> details(false));
        addButton(grid, tr("My orders"), this::orders);
        addButton(grid, tr("GraphQL orders"), this::gqlOrders);
        addButton(grid, tr("GraphQL profile"), this::gqlProfile);
        addButton(grid, tr("GraphQL buy"), this::gqlBuy);
        addButton(grid, tr("Long list"), this::longList);
        addButton(grid, tr(prefs.getBoolean("slow_start", false) ? "Slow start: on" : "Slow start: off"), this::toggleSlowStart);
        root.addView(grid);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(6), 0, dp(6));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        bar.addView(progress, new LinearLayout.LayoutParams(dp(24), dp(24)));
        status = new TextView(this);
        status.setText(tr("Tap a button to send a request"));
        status.setTextColor(Color.DKGRAY);
        status.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        retry = new Button(this);
        retry.setText(tr("Retry"));
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(v -> { if (lastAction != null) lastAction.run(); });
        bar.addView(retry);
        root.addView(bar);

        empty = new TextView(this);
        empty.setText(tr("Nothing found"));
        empty.setGravity(Gravity.CENTER);
        empty.setTextSize(16);
        empty.setVisibility(View.GONE);
        root.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80)));

        ListView list = new ListView(this);
        adapter = new ItemAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> addToCart(items.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.setFitsSystemWindows(true);
        frame.addView(root);
        setContentView(frame);
        if (Build.VERSION.SDK_INT >= 30 && !night()) {
            getWindow().getInsetsController().setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        }
        Log.i(TAG, "Started, sdk=" + Build.VERSION.SDK_INT);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        track("app_open");
        screenView();
        open(getIntent());
        autorun(getIntent());
    }

    /**
     * `adb shell am start -n app.phonescope.practice/.MainActivity -e action products` presses a button at launch:
     * for checks and for recording videos without tapping. The same names as the iPhone demo's -action.
     */
    private void autorun(Intent intent) {
        String action = intent == null ? null : intent.getStringExtra("action");
        if (action == null) return;
        switch (action) {
            case "products": products(); break;
            case "search": search(); break;
            case "login": login(); break;
            case "checkout": checkout(); break;
            case "http": plainHttp(); break;
            case "image": image(); break;
            case "error500": raw("GET", "https://" + BIN + "/status/500", null, "Error 500"); break;
            case "slow": raw("GET", "https://" + BIN + "/delay/5", null, "Slow 5s"); break;
            case "burst": burst(); break;
            case "log": logError(); break;
            case "card-leak": details(true); break;
            case "card": details(false); break;
            case "orders": orders(); break;
            case "gql-orders": gqlOrders(); break;
            case "gql-profile": gqlProfile(); break;
            case "gql-buy": gqlBuy(); break;
            case "long-list": longList(); break;
            default: Log.e(TAG, "Unknown action " + action);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        screenView();  // bug left in on purpose: on start this fires right after the one in onCreate
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        open(intent);
        autorun(intent);
    }

    /** Deep links: wiresay-practice://orders opens the orders, wiresay-practice://product/5 a product; the former phonescope-practice:// too. */
    private void open(Intent intent) {
        Uri uri = intent == null ? null : intent.getData();
        if (uri == null || !("wiresay-practice".equals(uri.getScheme()) || "phonescope-practice".equals(uri.getScheme()))) return;
        track("deeplink_opened", "url", uri.toString());  // not in the tracking plan
        if ("orders".equals(uri.getHost())) {
            orders();
        } else if ("product".equals(uri.getHost()) && !uri.getPathSegments().isEmpty()) {
            String id = uri.getPathSegments().get(0).replaceAll("[^0-9]", "");
            if (id.isEmpty()) return;
            run(() -> open(intent), "GET", API + "/products/" + id + "?select=title,description,price,stock", null,
                    r -> showProducts(new JSONArray().put(new JSONObject(r.text()))));
        } else {
            fail("Unknown link: " + uri);
        }
    }

    private boolean night() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void addButton(GridLayout grid, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setOnClickListener(v -> action.run());
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = dp(44);  // bug left in on purpose: a fixed height clips the text with a large font
        grid.addView(b, lp);
    }

    // ---------- Actions ----------

    private void products() {
        run(this::products, "GET", API + "/products?limit=20&select=title,description,price,stock", null, r -> {
            showProducts(new JSONObject(r.text()).getJSONArray("products"));
            track("product_list_viewed", "count", items.size());
        });
    }

    private void search() {
        run(this::search, "GET", API + "/products/search?q=phone&select=title,description,price,stock", null, r -> {
            showProducts(new JSONObject(r.text()).getJSONArray("products"));
            track("Search", "query", "phone");  // bug left in on purpose: the plan says "search"
        });
    }

    private void askLogin() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText user = new EditText(this);
        user.setHint("username");
        user.setText(username);
        EditText pass = new EditText(this);
        pass.setHint("password");
        pass.setText(password);
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(user);
        form.addView(pass);
        new AlertDialog.Builder(this)
                .setTitle(token == null ? "Log in" : "Session expired, log in again")
                .setView(form)
                .setPositiveButton("Log in", (d, w) -> {
                    username = user.getText().toString();
                    password = pass.getText().toString();
                    login();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void login() {
        try {
            JSONObject body = new JSONObject()
                    .put("username", username)
                    .put("password", password)
                    .put("expiresInMins", 5);
            run(this::login, "POST", API + "/auth/login", body.toString(), r -> {
                JSONObject j = new JSONObject(r.text());
                token = j.getString("accessToken");
                Log.i(TAG, "Logged in as " + j.optString("username"));
                track("login", "method", "password");
                showLines("Logged in as " + j.optString("firstName") + " " + j.optString("lastName"),
                        j.toString(2));
            });
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    private void profile() {
        if (token == null) {
            askLogin();
            return;
        }
        run(this::profile, "GET", API + "/auth/me", null, r -> {
            JSONObject j = new JSONObject(r.text());
            showLines(j.optString("firstName") + " " + j.optString("lastName") + " · " + j.optString("email"),
                    j.toString(2));
        });
    }

    private void checkout() {
        try {
            JSONObject body = new JSONObject()
                    .put("order_id", 1001)
                    .put("card_number", "4111 1111 1111 1111")
                    .put("cvv", "123")
                    .put("api_key", "sk_test_demo_51HxYzDummyKey")
                    .put("items", new JSONArray().put(new JSONObject().put("id", 1).put("qty", 2)));
            run(this::checkout, "POST", "https://" + BIN + "/post", body.toString(),
                    r -> {
                        showLines("Order sent (secrets should be masked in Wiresay)", pretty(r.text()));
                        // bug left in on purpose: a typo in the event name
                        track("purchse", "order_id", 1001, "revenue", 29.98, "currency", "USD");
                    });
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    private void plainHttp() {
        run(this::plainHttp, "GET", "http://" + BIN + "/get?session_id=abc123&lang=en", null,
                r -> showLines("Plain HTTP, no TLS", pretty(r.text())));
    }

    private void image() {
        run(this::image, "GET", API + "/image/400x200/008080/ffffff?text=Wiresay+Practice", null, r -> {
            Bitmap bmp = BitmapFactory.decodeByteArray(r.body, 0, r.body.length);
            items.clear();
            Item it = new Item("Image " + (bmp == null ? "?" : bmp.getWidth() + "×" + bmp.getHeight()),
                    r.body.length + " bytes");
            it.image = bmp;
            items.add(it);
            adapter.notifyDataSetChanged();
        });
    }

    private void burst() {
        lastAction = this::burst;
        busy("Sending 10 requests in parallel…");
        items.clear();
        adapter.notifyDataSetChanged();
        AtomicInteger left = new AtomicInteger(10);
        for (int i = 1; i <= 10; i++) {
            String url = API + "/products/" + i + "?select=title,price";
            io.execute(() -> {
                Result r = http("GET", url, null);
                ui.post(() -> {
                    String line = r.error != null ? r.error.getClass().getSimpleName() : r.code + " · " + r.ms + " ms";
                    items.add(new Item(url.replace(API, ""), line));
                    adapter.notifyDataSetChanged();
                    if (left.decrementAndGet() == 0) done("Burst finished");
                });
            });
        }
    }

    /**
     * The screen is ready, the server isn't: GET /v1/orders on a host that doesn't exist. With a stub in Wiresay
     * it shows the orders, an empty state, long names, unknown statuses and errors, like the real backend would.
     */
    private void orders() {
        lastAction = this::orders;
        busy("GET " + ORDERS);
        io.execute(() -> {
            Result r = http("GET", ORDERS, null);
            ui.post(() -> {
                if (isFinishing()) return;
                if (r.error instanceof UnknownHostException) {
                    fail("The orders server isn't ready yet. Add a stub for api.demo-shop.test in Wiresay");
                    showLines("No backend", "GET " + ORDERS + "\n\nThe host doesn't exist. Wiresay → Stubs → "
                            + "Import → stubs/orders.json from github.com/olehartsybashevCA/phonescope-practice, or create a stub for this address.");
                } else if (r.error != null) {
                    fail(explain(r.error));
                } else if (r.code >= 400) {
                    fail("Couldn't load your orders (" + r.code + "), try again later");
                    items.clear();
                    adapter.notifyDataSetChanged();
                } else {
                    try {
                        showOrders(new JSONObject(r.text()).getJSONArray("orders"));
                        track("orders_viewed", "count", items.size());
                        done(r.code + " · " + r.ms + " ms · " + items.size() + " orders");
                    } catch (Exception e) {
                        Log.e(TAG, "Bad orders response", e);
                        fail("Unexpected response: " + e.getMessage());
                    }
                }
            });
        });
    }

    private void showOrders(JSONArray arr) throws Exception {
        items.clear();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if ("on_the_way".equals(o.optString("status"))) notifyOnTheWay(o.optInt("id"));
            items.add(orderRow(o));
        }
        showOrderList();
    }

    /** One order as a list row. GraphQL writes statuses in capitals (ON_THE_WAY), the REST stub in small letters. */
    private static Item orderRow(JSONObject o) {
        String status;
        switch (o.optString("status").toLowerCase(java.util.Locale.US)) {
            case "new": status = "New"; break;
            case "on_the_way": status = "On the way"; break;
            case "delivered": status = "Delivered"; break;
            case "cancelled": status = "Cancelled"; break;
            default: status = o.optString("status", "?");  // an unknown status is shown as is
        }
        String eta = o.isNull("eta") ? "" : o.optString("eta");
        return new Item("#" + o.optInt("id") + " · " + status + " · $" + String.format(java.util.Locale.US, "%.2f", o.optDouble("total")),
                o.optString("title") + " · " + o.optInt("items") + " items" + (eta.isEmpty() ? "" : " · " + eta));
    }

    private void showOrderList() {
        empty.setText(items.isEmpty() ? "No orders yet. Your first order will show up here" : "Nothing found");
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    // ---------- GraphQL ----------

    private void graphql(Runnable again, String name, String query, JSONObject variables, OnOk ok) {
        try {
            JSONObject body = new JSONObject().put("operationName", name).put("query", query).put("variables", variables);
            run(again, "POST", GRAPHQL, body.toString(), ok);
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    /** The first of the errors a GraphQL server puts inside a 200 answer, or null when there are none. */
    private static JSONObject graphqlError(JSONObject answer) {
        JSONArray errors = answer.optJSONArray("errors");
        return errors == null || errors.length() == 0 ? null : errors.optJSONObject(0);
    }

    /** Orders and recommendations in one request. Two bugs are left in on purpose, see the comments. */
    private void gqlOrders() {
        try {
            graphql(this::gqlOrders, "GetOrders",
                    "query GetOrders($first: Int!) {\n  orders(first: $first) { id title status total items eta }\n"
                            + "  recommendations { id title price }\n}",
                    new JSONObject().put("first", 20), r -> {
                        items.clear();
                        adapter.notifyDataSetChanged();
                        List<Item> rows = new ArrayList<>();
                        // bug left in on purpose: "errors" is never read, so a failed request looks like "no orders"
                        JSONObject data = new JSONObject(r.text()).optJSONObject("data");
                        if (data != null) {
                            JSONArray orders = data.getJSONArray("orders");
                            for (int i = 0; i < orders.length(); i++) rows.add(orderRow(orders.getJSONObject(i)));
                            // bug left in on purpose: the schema lets recommendations be null, and then this line
                            // throws and the orders that did arrive are not shown either
                            JSONArray recs = data.getJSONArray("recommendations");
                            for (int i = 0; i < recs.length(); i++) {
                                JSONObject p = recs.getJSONObject(i);
                                rows.add(new Item("Recommended: " + p.optString("title"), "$" + p.optString("price")));
                            }
                        }
                        items.addAll(rows);
                        showOrderList();
                    });
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    /** The profile reads "errors" the way every GraphQL screen should: compare it with the orders. */
    private void gqlProfile() {
        graphql(this::gqlProfile, "GetProfile", "query GetProfile {\n  me { id name email loyaltyPoints }\n}",
                new JSONObject(), r -> {
                    JSONObject answer = new JSONObject(r.text());
                    JSONObject error = graphqlError(answer);
                    if (error != null) {
                        JSONObject ext = error.optJSONObject("extensions");
                        if (ext != null && "UNAUTHENTICATED".equals(ext.optString("code"))) {
                            fail("Session expired");
                            askLogin();
                        } else {
                            fail("Couldn't load your profile: " + error.optString("message", "unknown error"));
                        }
                        items.clear();
                        adapter.notifyDataSetChanged();
                        throw new Handled();
                    }
                    JSONObject me = answer.getJSONObject("data").getJSONObject("me");
                    showLines(me.optString("name") + " · " + me.optString("email"),
                            me.optInt("loyaltyPoints") + " loyalty points");
                });
    }

    /** A mutation. Two bugs are left in on purpose, see the comments. */
    private void gqlBuy() {
        try {
            JSONObject input = new JSONObject()
                    .put("productId", "p-2")
                    .put("quantity", "2")  // bug left in on purpose: the schema wants a number (Int!), this is text
                    .put("promoCode", "WELCOME");
            graphql(this::gqlBuy, "PlaceOrder",
                    "mutation PlaceOrder($input: PlaceOrderInput!) {\n  placeOrder(input: $input) {\n"
                            + "    order { id title status total }\n    pointsEarned\n  }\n}",
                    new JSONObject().put("input", input), r -> {
                        // bug left in on purpose: success is assumed, "errors" is never read
                        JSONObject data = new JSONObject(r.text()).optJSONObject("data");
                        JSONObject placed = data == null ? null : data.optJSONObject("placeOrder");
                        JSONObject order = placed == null ? null : placed.optJSONObject("order");
                        showLines("Order placed", order == null ? "Thank you! We'll email you the details."
                                : "#" + order.optString("id") + " · " + order.optString("title") + " · $" + order.optString("total")
                                        + "\n+" + placed.optInt("pointsEarned") + " loyalty points");
                    });
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    /** 500 rows that take a while to draw: scroll it and run Wiresay's smoothness check. */
    private void longList() {
        lastAction = null;
        items.clear();
        for (int i = 1; i <= 500; i++) items.add(new Item("Row " + i, "A row that is slow to draw"));
        done("500 rows, scroll them");
        jank = true;
        empty.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void toggleSlowStart() {
        boolean on = !prefs.getBoolean("slow_start", false);
        prefs.edit().putBoolean("slow_start", on).apply();
        Toast.makeText(this, on ? "Slow start is on: restart the app" : "Slow start is off: restart the app",
                Toast.LENGTH_LONG).show();
    }

    private void addToCart(Item it) {
        if (it.id == 0) return;
        // bug left in on purpose: the plan requires price and currency
        track("add_to_cart", "product_id", it.id);
        Toast.makeText(this, "Added to cart: " + it.title, Toast.LENGTH_SHORT).show();
    }

    private void notifyOnTheWay(int orderId) {
        if (ordersNotified) return;
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        ordersNotified = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(NOTIFY_CHANNEL, "Orders", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, NOTIFY_CHANNEL) : new Notification.Builder(this);
        nm.notify(orderId, b.setSmallIcon(android.R.drawable.stat_notify_more)
                .setContentTitle("Order #" + orderId + " is on the way")
                .setContentText("The courier will arrive today")
                .build());
    }

    // ---------- Analytics ----------

    private void screenView() {
        track("screen_view", "screen", "home");
    }

    /** One Mixpanel event per request; the response doesn't matter. */
    private void track(String event, Object... kv) {
        try {
            JSONObject props = new JSONObject()
                    .put("token", "demo-project-token")
                    .put("distinct_id", deviceId)
                    .put("time", System.currentTimeMillis())
                    .put("$os", "Android")
                    .put("app_version", "1.2");
            for (int i = 0; i + 1 < kv.length; i += 2) props.put((String) kv[i], kv[i + 1]);
            JSONArray batch = new JSONArray().put(new JSONObject().put("event", event).put("properties", props));
            String data = Base64.encodeToString(batch.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            String body = "data=" + URLEncoder.encode(data, "UTF-8");
            io.execute(() -> postForm(MIXPANEL, body));
        } catch (Exception e) {
            Log.w(TAG, "Analytics event " + event + " not sent", e);
        }
    }

    private void postForm(String url, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", "WiresayPractice/1.2 (Android " + Build.VERSION.RELEASE + ")");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
        } catch (Exception e) {
            Log.w(TAG, "Analytics request failed", e);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------- Languages ----------

    /** Translations for Wiresay's app language check. "My orders" is left untranslated in Russian on purpose. */
    private static final Map<String, Map<String, String>> TR = new HashMap<>();

    static {
        String[][] ru = {
                {"Products", "Товары"}, {"Search", "Поиск"}, {"Login", "Вход"}, {"Profile", "Профиль"},
                {"Checkout", "Оплата"}, {"Image", "Картинка"}, {"Error 500", "Ошибка 500"}, {"Slow 5s", "Медленно 5 с"},
                {"Burst ×10", "Пачка ×10"}, {"Log error", "Ошибка в лог"}, {"Crash", "Падение"},
                {"Card (leak)", "Карточка (утечка)"}, {"Card (no leak)", "Карточка (без утечки)"},
                {"Long list", "Длинный список"}, {"Slow start: on", "Медленный старт: вкл"},
                {"Slow start: off", "Медленный старт: выкл"}, {"Tap a button to send a request", "Нажмите кнопку, чтобы отправить запрос"},
                {"Nothing found", "Ничего не найдено"}, {"Retry", "Повторить"},
                {"GraphQL orders", "GraphQL: заказы"}, {"GraphQL profile", "GraphQL: профиль"},
                {"GraphQL buy", "GraphQL: покупка"},
        };
        String[][] de = {
                {"Products", "Produkte"}, {"Search", "Suche"}, {"Login", "Anmelden"}, {"Profile", "Profil"},
                {"Checkout", "Bezahlen"}, {"Image", "Bild"}, {"Error 500", "Fehler 500"}, {"Slow 5s", "Langsam 5 s"},
                {"Burst ×10", "Serie ×10"}, {"Log error", "Fehler protokollieren"}, {"Crash", "Absturz"},
                {"Card (leak)", "Karte (Speicherleck)"}, {"Card (no leak)", "Karte (ohne Speicherleck)"},
                {"My orders", "Meine Bestellungen"}, {"Long list", "Lange Liste"},
                {"Slow start: on", "Langsamer Start: an"}, {"Slow start: off", "Langsamer Start: aus"},
                {"Tap a button to send a request", "Tippe auf eine Schaltfläche, um eine Anfrage zu senden"},
                {"Nothing found", "Nichts gefunden"}, {"Retry", "Wiederholen"},
                {"GraphQL orders", "GraphQL: Bestellungen"}, {"GraphQL profile", "GraphQL: Profil"},
                {"GraphQL buy", "GraphQL: Kauf"},
        };
        TR.put("ru", toMap(ru));
        TR.put("de", toMap(de));
    }

    private static Map<String, String> toMap(String[][] pairs) {
        Map<String, String> m = new HashMap<>();
        for (String[] p : pairs) m.put(p[0], p[1]);
        return m;
    }

    private String tr(String en) {
        Map<String, String> m = TR.get(getResources().getConfiguration().getLocales().get(0).getLanguage());
        String s = m == null ? null : m.get(en);
        return s == null ? en : s;
    }

    private void logError() {
        Log.w(TAG, "Something looks odd: cart total is negative");
        Log.e(TAG, "Failed to parse response", new IllegalStateException("Expected BEGIN_OBJECT but was STRING"));
        done("Wrote a warning and an error to logcat (tag " + TAG + ")");
    }

    /** Opens a product card; go back and repeat to see memory grow (or not) in Wiresay's leak check. */
    private void details(boolean leak) {
        startActivity(new android.content.Intent(this, DetailsActivity.class).putExtra("leak", leak));
    }

    private void crash() {
        throw new RuntimeException("Demo crash: button pressed on purpose");
    }

    private void raw(String method, String url, String body, String label) {
        run(() -> raw(method, url, body, label), method, url, body,
                r -> showLines(label + " → " + r.code, pretty(r.text())));
    }

    // ---------- Network ----------

    interface OnOk { void handle(Result r) throws Exception; }

    /** Thrown by a handler that has already shown its own error: an answer with code 200 can still be a failure. */
    static final class Handled extends Exception {}

    private void run(Runnable again, String method, String url, String body, OnOk ok) {
        lastAction = again;
        busy(method + " " + url);
        io.execute(() -> {
            Result r = http(method, url, body);
            ui.post(() -> {
                if (isFinishing()) return;
                if (r.error != null) {
                    fail(explain(r.error));
                } else if (r.code == 401) {
                    fail("Session expired (401)");
                    askLogin();
                } else if (r.code >= 400) {
                    fail("Server error " + r.code + ", try again later");
                    showLines("Response " + r.code, pretty(r.text()));
                } else {
                    try {
                        ok.handle(r);
                        done(r.code + " · " + r.ms + " ms · " + r.body.length + " bytes");
                    } catch (Handled e) {
                        Log.w(TAG, "The server reported an error inside its answer from " + url);
                    } catch (Exception e) {
                        Log.e(TAG, "Bad response from " + url, e);
                        fail("Unexpected response: " + e.getMessage());
                    }
                }
            });
        });
    }

    private Result http(String method, String url, String body) {
        Result r = new Result();
        long start = System.currentTimeMillis();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestProperty("User-Agent", "WiresayPractice/1.2 (Android " + Build.VERSION.RELEASE + ")");
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("X-Request-Id", UUID.randomUUID().toString());
            if (token != null && url.startsWith(API)) c.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            r.code = c.getResponseCode();
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            r.body = in == null ? new byte[0] : readAll(in);
            Log.d(TAG, method + " " + url + " → " + r.code);
        } catch (Exception e) {
            r.error = e;
            Log.e(TAG, method + " " + url + " failed", e);
        } finally {
            if (c != null) c.disconnect();
            r.ms = System.currentTimeMillis() - start;
        }
        return r;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = s.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static String explain(Exception e) {
        if (e instanceof SocketTimeoutException) return "Server is not responding (timeout)";
        if (e instanceof UnknownHostException || e instanceof ConnectException) return "No internet connection";
        if (e instanceof SSLException) return "Secure connection failed: is the proxy certificate installed?";
        return "Network error: " + e.getClass().getSimpleName() + " " + e.getMessage();
    }

    private static String pretty(String text) {
        try {
            return new JSONObject(text).toString(2);
        } catch (Exception e) {
            return text;
        }
    }

    // ---------- Screen states ----------

    private void busy(String text) {
        jank = false;
        progress.setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        status.setTextColor(Color.DKGRAY);
        status.setText(text);
    }

    private void done(String text) {
        progress.setVisibility(View.GONE);
        status.setTextColor(Color.rgb(0, 120, 0));
        status.setText(text);
    }

    private void fail(String text) {
        progress.setVisibility(View.GONE);
        retry.setVisibility(lastAction != null ? View.VISIBLE : View.GONE);
        status.setTextColor(Color.rgb(190, 0, 0));
        status.setText(text);
    }

    private void showProducts(JSONArray arr) throws Exception {
        items.clear();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.getJSONObject(i);
            Item it = new Item(p.optString("title") + " · $" + p.optString("price"), p.optString("description"));
            it.id = p.optInt("id");
            // A stub or an "Empty response" check can set stock to 0: the screen must say so
            it.badge = p.has("stock") && p.optInt("stock", -1) == 0 ? "Out of stock" : null;
            items.add(it);
        }
        empty.setText(tr("Nothing found"));
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void showLines(String head, String text) {
        items.clear();
        Item it = new Item(head, text);
        it.mono = true;
        items.add(it);
        empty.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---------- List ----------

    static final class Result {
        int code;
        byte[] body = new byte[0];
        long ms;
        Exception error;

        String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    static final class Item {
        final String title;
        final String subtitle;
        boolean mono;
        Bitmap image;
        int id;
        String badge;

        Item(String title, String subtitle) {
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private final class ItemAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Item it = items.get(i);
            if (jank) SystemClock.sleep(25);  // a row that is slow to draw: dropped frames while scrolling
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));

            TextView t = new TextView(MainActivity.this);
            t.setText(it.badge == null ? it.title : it.title + "  ·  " + it.badge);
            // bug left in on purpose: black stays black, invisible on the dark background in dark mode
            t.setTextColor(it.badge == null ? Color.BLACK : Color.rgb(190, 0, 0));
            t.setTextSize(15);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(t);

            TextView s = new TextView(MainActivity.this);
            s.setText(it.subtitle);
            s.setTextColor(Color.DKGRAY);
            if (it.mono) {
                s.setTypeface(Typeface.MONOSPACE);
                s.setTextSize(11);
                s.setTextIsSelectable(true);
            } else {
                s.setMaxLines(3);
                s.setEllipsize(TextUtils.TruncateAt.END);
            }
            row.addView(s);

            if (it.image != null) {
                ImageView img = new ImageView(MainActivity.this);
                img.setImageBitmap(it.image);
                img.setAdjustViewBounds(true);
                row.addView(img);
            }
            return row;
        }
    }
}
