package dev.lyn.studio;

import dev.lyn.LynConfig;
import dev.lyn.json.LynJson;
import dev.lyn.ui.RemoteRegistry;
import dev.lyn.util.Java8;

import java.util.*;

/**
 * What Studio's and the Admin Console's pages show that differs between Lyn ports: the framework's name, language and
 * file extension, the sections this port has, and the texts and code samples in Clojure. The pages themselves
 * (resources/dev/lyn/studio/ui) are the same files in every port.
 *
 * <p>The texts are HTML written here, never user data: the pages put them in as they are.
 */
public final class PortInfo {
    /** Every Studio section (tab.section); the pages hide the ones a port leaves out. */
    public static final List<String> STUDIO_FEATURES = Java8.listOf(
        "overview.summary", "overview.env", "overview.cache",
        "routes.pages", "routes.endpoints", "routes.rpc", "routes.services", "routes.playground",
        "graph",
        "auth.impersonation", "auth.matrix", "auth.global", "auth.builtin",
        "db.tables", "db.sql", "db.migrations", "db.queue", "db.connections",
        "activity.live", "activity.schedules", "activity.mail",
        "ui.catalog", "ui.crud", "ui.export", "ui.install",
        "profiler",
        "diagnostics", "diagnostics.files");

    /** Every feature of the Admin Console. */
    public static final List<String> ADMIN_FEATURES = Java8.listOf(
        "groups", "login", "devLogin", "rbac", "rbac.inspect", "docs", "csv.import", "csv.export");

    private PortInfo() {}

    /** Without the sent mail in production, where none is kept. (lyn-clojure has no workflows and no traces to show, and no collection of components on GitHub yet.) */
    public static List<String> studioFeatures(boolean production) {
        List<String> out = new ArrayList<>(STUDIO_FEATURES);
        if (production) out.remove("activity.mail");
        return out;
    }

    /** {@code fileExt} is the extension that the project's generators write (lyn.json's "extension"). */
    public static Map<String, Object> framework(LynConfig config) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", "Lyn Clojure");
        out.put("id", "lyn-clojure");
        out.put("lang", "clojure");
        out.put("version", LynConfig.VERSION);
        out.put("fileExt", "." + config.extension);
        out.put("runtime", "Clojure");
        out.put("runtimeVersion", clojure() + ", Java " + System.getProperty("java.version"));
        out.put("componentsRepo", RemoteRegistry.DEFAULT_REPO);
        out.put("keywords", Java8.listOf("ns", "def", "defn", "defn-", "defcomponent", "defmacro", "fn", "let", "if", "when", "cond", "case", "do", "for", "doseq", "loop", "recur",
            "state", "set!", "nil", "true", "false", "lynclj", "clojure"));
        return out;
    }

    /** The version of Clojure (looked up by its name: Studio shows it, and nothing depends on it). */
    private static Object clojure() {
        try {
            return Class.forName("clojure.lang.RT").getMethod("var", String.class, String.class).invoke(null, "clojure.core", "clojure-version")
                instanceof java.util.concurrent.Callable<?> c ? c.call() : "";
        } catch (Exception e) {
            return "";
        }
    }

    public static Map<String, String> studioText() {
        return Java8.stringMap(
            "envEmpty", "No .env variables loaded. Lyn reads the file <code>.env</code> in the project folder.",
            "cacheEmpty", "Nothing is cached. Keep a slow result with <code>(cache/remember \"key\" 60 (load-it))</code>.",
            "servicesEmpty", "No remote microservices registered. Call <code>(dev.lyn.service.LynService/register \"billing\" \"http://...\" secret)</code> in app/setup.clj.",
            "rpcPlaceholder", "Server function name (e.g. save-task)",
            "middlewareEmpty", "No global middlewares registered via <code>(.use app ...)</code>.",
            "accountsEmpty", "No accounts discovered. Connect a DB with a <code>users</code> table, or name yours with <code>(auth/accounts! {:table :people})</code> in app/setup.clj.",
            "dbNotConnected", "No database connected. Set <code>\"database\": \"database/app.sqlite\"</code> in lyn.json (it needs the <code>sqlite3</code> program"
                + " or a SQLite JDBC driver in lib/), or call <code>(db/connect! (fn [] ...))</code> in app/setup.clj.",
            "queueEmpty", "No active or delayed jobs in queue. Dispatch jobs with <code>(queue/dispatch! :job-name {...})</code>.",
            "queueProgressEmpty", "No tracked progress yet. Call <code>(queue/progress! percent message)</code> inside a job.",
            "liveEmpty", "No channels. Pages may follow every channel until the app names its own with <code>(channel/allow! \"orders\" \"orders:*\")</code> in app/setup.clj.",
            "liveEventsEmpty", "No events yet. The app sends one with <code>(channel/notify! \"orders\" {:id 1})</code>.",
            "schedulesEmpty", "No scheduled tasks. Add one with <code>(schedule/daily! :clean-up \"03:00\" clean-up)</code> in app/setup.clj.",
            "schedulesNote", "Due tasks run while <code>lynclj schedule:work</code> runs, or when cron calls <code>lynclj schedule:run</code> every minute. The dev server"
                + " doesn't start them. Run now starts the app's setup and the task in a process of its own; the lock of <code>.withoutOverlapping</code>"
                + " covers other processes only when they share the cache store.",
            "mailEmpty", "No mail yet. Mail sent with <code>(mail/send! {:to ... :subject ... :html ...})</code> shows here; queued mail does once a queue worker has sent it.",
            "crudAuthLabel", "Protect with <code>^:auth</code>",
            "bundlePlaceholder", "{\"schema\":\"lyn-ui/v1\",\"name\":\"MyCard\",\"language\":\"lynclj\",\"source\":\"(defcomponent MyCard [title] ...)\"}");
    }

    public static Map<String, String> adminText() {
        return Java8.stringMap(
            "emptyTitle", "Quickstart — Mark Endpoints &amp; Server Functions with :admin",
            "emptyIntro", "No admin endpoints or server functions were discovered yet. Add <code>^{:admin {...}}</code> to any endpoint (<code>:get \"/...\"</code>),"
                + " server function, or plain <code>.lynclj</code> function (or create routes under <code>/api/admin/*</code>):",
            "emptyCode", String.join("\n",
                "(defn list-admin-users",
                "  {:get \"/api/admin/users\" :auth :admin",
                "   :admin {:group \"Users\" :type :table :title \"All Users\"}}",
                "  ([] (list-admin-users \"\"))",
                "  ([search] ...))",
                "",
                "(defn import-admin-users",
                "  {:post \"/api/admin/users/import\" :auth :admin",
                "   :admin {:group \"Users\" :type :import :title \"Import Users CSV\" :columns [:name :email :role]}}",
                "  [^UploadedFile file ^boolean dry-run] ...)"),
            "discoveryAttribute", ":admin",
            "discoveryRegistered", "AdminRegistry/register",
            // {name} raw; {nameJson}, {iconJson}, {descriptionJson} as JSON strings; {order}, {nextOrder} numbers;
            // {slug} the group's slug and {slugIdent} the slug with non-alphanumerics as _
            "groupSnippet", String.join("\n",
                ";; app/setup.clj: the tab \"{name}\"",
                "(dev.lyn.AdminGroups/group {nameJson} {iconJson} {order} {descriptionJson})",
                "",
                ";; Another endpoint or admin-only function in this tab (in a .lynclj file):",
                "(defn example-{slugIdent}",
                "  {:get \"/api/admin/{slug}/example\" :auth :admin",
                "   :admin {:group {nameJson} :type :table :title \"New Panel\" :order {nextOrder}}}",
                "  []",
                "  {:items []})"),
            "permissionAttr", ":permission",
            "rbacDbWarn", "<strong>Database not connected:</strong> Roles and User Groups are kept in this process's memory and end with it. Set"
                + " <code>\"database\"</code> in lyn.json or call <code>(db/connect! ...)</code> in app/setup.clj to keep them.",
            "rbacNoPermissions", "No permission objects match. Add <code>&lt;div permission=\"key\"&gt;</code> or <code>(permitted? \"key\")</code> in a"
                + " <code>.lynclj</code> component, or define a custom permission object in the Permission Objects tab.");
    }

    /** The Admin Console's Docs tab: sections of HTML with the tokens the page fills in. */
    @SuppressWarnings("unchecked")
    public static List<Object> adminDocs() {
        Object sections = LynJson.parseObject(SharedUi.resource("/dev/lyn/studio/admin-docs.json")).get("sections");
        return sections instanceof List<?> ? (List<Object>) sections : Collections.emptyList();
    }

    /** The "Built-in" list of Studio's Auth &amp; Middleware tab. */
    public static List<Map<String, Object>> builtinMiddlewares() {
        return Java8.listOf(
            builtin("Security headers", "(page/header! \"X-Frame-Options\" \"DENY\")",
                "Every answer gets X-Content-Type-Options, X-Frame-Options, Referrer-Policy and Cross-Origin-Opener-Policy (and HSTS over HTTPS with \"hsts\": true in lyn.json); a header the app sets itself is kept"),
            builtin("LynApp/sessionMiddleware", "(.use app (LynApp/sessionMiddleware nil))",
                "Signs in the user of the session cookie that auth/sign-in! sets, or of an Authorization: Bearer token from LynAuth/issueApiToken"),
            builtin(":auth", "^:auth or ^{:auth :admin}", "Requires a signed-in user and optionally an ability (302 to \"login_path\" of lyn.json, or 401 on pages, 401/403 on endpoints and server functions)"),
            builtin(":permission", "^{:permission \"tasks.delete\"}", "Requires a permission that roles and user groups grant (401/403)"),
            builtin(":rate-limit", "^{:rate-limit [60 60]}", "Per-address rate limit (requests, seconds) with HTTP 429"),
            builtin(":middleware", "^{:middleware [:audit]}", "Runs a middleware registered with (.middleware app \"audit\" ...), around one page, endpoint or server function"));
    }

    private static Map<String, Object> builtin(String name, String usage, String description) {
        return Java8.linkedMap("name", name, "usage", usage, "description", description);
    }
}
