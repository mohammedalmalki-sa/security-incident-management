package dev.blue;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.Executors;

public final class App {
    private static final String CSS="""
      :root{color-scheme:light;--ink:#14243c;--muted:#64748b;--accent:#086a65;--line:#dbe4eb}
      *{box-sizing:border-box}body{margin:0;background:#f1f5f9;color:var(--ink);font:15px/1.6 system-ui,sans-serif}
      header{background:#132b3b;color:white;padding:22px max(24px,calc((100vw - 1060px)/2));}
      header a{color:#fff;text-decoration:none;font-weight:700;letter-spacing:.5px}main{max-width:1060px;margin:28px auto;padding:0 20px}
      h1{font-size:30px;line-height:1.2;margin:10px 0}h2{font-size:20px;margin:0 0 14px}.muted{color:var(--muted)}
      .card{background:white;border:1px solid var(--line);border-radius:12px;padding:22px;margin:18px 0}
      label{display:block;font-weight:600;margin-top:12px}input,select,textarea{font:inherit;width:100%;border:1px solid #bccbd6;border-radius:7px;padding:9px;background:white;color:var(--ink)}
      textarea{min-height:90px}button{font:inherit;color:white;background:var(--accent);border:0;border-radius:7px;padding:9px 17px;margin-top:16px;cursor:pointer}
      table{border-collapse:collapse;width:100%}th,td{padding:10px;text-align:left;border-bottom:1px solid var(--line)}th{font-size:12px;text-transform:uppercase;letter-spacing:.5px}
      a{color:#086a65}pre{white-space:pre-wrap;word-break:break-word;font:inherit}small{color:var(--muted)}.pill{display:inline-block;padding:2px 9px;border-radius:12px;background:#d9efed;color:#065650;font-size:12px}
      .critical,.high{background:#fee4e1;color:#9b241a}.medium{background:#fef0c8;color:#855500}.scroll{overflow:auto}
      @media(min-width:800px){.grid{display:grid;grid-template-columns:2fr 1fr;gap:20px}}
      """;
    private final Store db;
    private final String csrf;
    private final int port;
    App(Store db,int port){
        this.db=db;this.port=port;byte[] b=new byte[24];new SecureRandom().nextBytes(b);csrf=HexFormat.of().formatHex(b);
    }
    static String h(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    private String layout(String content){
        return "<!doctype html><html lang='en'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Defense Desk | Incident Manager</title><style>"+CSS+"</style><header><a href='/'>DEFENSE DESK / Incident Manager</a></header><main>"+content+"</main></html>";
    }
    private String token(){return "<input type='hidden' name='csrf' value='"+csrf+"'>";}
    private static Map<String,String> form(String raw){
        Map<String,String> values=new HashMap<>();
        if(raw==null||raw.isEmpty())return values;
        for(String kv:raw.split("&",-1)){
            String[] p=kv.split("=",2);
            String key=URLDecoder.decode(p[0],StandardCharsets.UTF_8);
            if(key.isEmpty()||values.containsKey(key))throw new IllegalArgumentException("Duplicate or empty form parameter");
            values.put(key,p.length==2?URLDecoder.decode(p[1],StandardCharsets.UTF_8):"");
        }
        return values;
    }
    private static String options(Enum<?>[] values){StringBuilder b=new StringBuilder();for(Enum<?> v:values)b.append("<option>").append(v.name()).append("</option>");return b.toString();}
    private String home()throws SQLException{
        StringBuilder rows=new StringBuilder();
        for(Store.Incident i:db.list()){
            rows.append("<tr><td><a href='/case?id=").append(i.id()).append("'>#").append(i.id()).append(" ").append(h(i.title())).append("</a></td><td><span class='pill ").append(i.severity().name().toLowerCase(Locale.ROOT)).append("'>").append(i.severity()).append("</span></td><td>").append(i.status()).append("</td><td><small>").append(h(i.updated())).append("</small></td></tr>");
        }
        return layout("<h1>Incident queue</h1><p class='muted'>"+db.openCount()+" active cases · local analyst workspace</p><div class='grid'><section class='card scroll'><h2>Cases</h2><table><thead><tr><th>Incident</th><th>Severity</th><th>Status</th><th>Updated (UTC)</th></tr></thead><tbody>"+rows+"</tbody></table></section><section class='card'><h2>Open a case</h2><form action='/create' method='post'>"+token()+"<label>Title<input name='title' required maxlength='120'></label><label>Severity<select name='severity'>"+options(Store.Severity.values())+"</select></label><label>Summary<textarea name='summary' required maxlength='4000'></textarea></label><button>Create case</button></form></section></div>");
    }
    private String detail(long id)throws SQLException{
        Store.Incident i=db.get(id);StringBuilder timeline=new StringBuilder(),statuses=new StringBuilder();
        for(Store.Audit a:db.audit(id))timeline.append("<div class='card'><small>").append(h(a.time())).append("</small><h3>").append(h(a.action())).append("</h3><pre>").append(h(a.details())).append("</pre></div>");
        for(Store.Status s:Store.Status.values())if(Store.allowed(i.status(),s))statuses.append("<option>").append(s).append("</option>");
        long minutes=Math.max(0,java.time.Duration.between(java.time.Instant.parse(i.created()),java.time.Instant.parse(i.updated())).toMinutes());
        return layout("<a href='/'>← All cases</a><h1>#"+id+" · "+h(i.title())+"</h1><p class='muted'>"+i.severity()+" · "+i.status()+" · Created to last status change: "+minutes+" min</p><section class='card'><h2>Summary</h2><pre>"+h(i.summary())+"</pre></section><div class='grid'><section><h2>Audit timeline</h2>"+timeline+"</section><section><div class='card'><h2>Change status</h2><form action='/transition' method='post'>"+token()+"<input type='hidden' name='id' value='"+id+"'><label>Next status<select name='status'>"+statuses+"</select></label><label>Rationale<textarea name='rationale' required maxlength='2000'></textarea></label><button>Update status</button></form></div><div class='card'><h2>Record evidence</h2><form action='/evidence' method='post'>"+token()+"<input type='hidden' name='id' value='"+id+"'><label>Reference or SHA-256<input name='reference' required maxlength='300'></label><label>Analyst note<textarea name='note' required maxlength='2000'></textarea></label><button>Add evidence reference</button></form></div></section></div>");
    }
    private static void respond(HttpExchange ex,int status,String body)throws IOException{
        ex.getResponseHeaders().set("Content-Type","text/html; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control","no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        ex.getResponseHeaders().set("Content-Security-Policy","default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);ex.sendResponseHeaders(status,bytes.length);try(OutputStream out=ex.getResponseBody()){out.write(bytes);}
    }
    private static void redirect(HttpExchange ex,String path)throws IOException{
        ex.getResponseHeaders().set("Cache-Control","no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        ex.getResponseHeaders().set("Location",path);ex.sendResponseHeaders(303,-1);ex.close();
    }
    private void handle(HttpExchange ex)throws IOException{
        try{
            String host=ex.getRequestHeaders().getFirst("Host");
            if(!("127.0.0.1:"+port).equals(host)&&!("localhost:"+port).equals(host)){respond(ex,403,"Forbidden host");return;}
            String path=ex.getRequestURI().getPath();
            if("GET".equals(ex.getRequestMethod())){
                if("/".equals(path)){respond(ex,200,home());return;}
                if("/case".equals(path)){respond(ex,200,detail(Long.parseLong(form(ex.getRequestURI().getRawQuery()).get("id"))));return;}
                respond(ex,404,"Not found");return;
            }
            if(!"POST".equals(ex.getRequestMethod())){respond(ex,405,"Method not allowed");return;}
            String type=ex.getRequestHeaders().getFirst("Content-Type");
            if(type==null||!type.split(";",2)[0].strip().equalsIgnoreCase("application/x-www-form-urlencoded")){respond(ex,415,"Unsupported content type");return;}
            byte[] body=ex.getRequestBody().readNBytes(16385);
            if(body.length>16384){respond(ex,413,"Request too large");return;}
            Map<String,String> f=form(new String(body,StandardCharsets.UTF_8));
            if(!csrf.equals(f.get("csrf"))){respond(ex,403,"Invalid CSRF token");return;}
            if("/create".equals(path)){long id=db.create(f.get("title"),Store.Severity.valueOf(f.getOrDefault("severity","")),f.get("summary"));redirect(ex,"/case?id="+id);return;}
            if("/transition".equals(path)||"/evidence".equals(path)){
                long id=Long.parseLong(f.get("id"));
                if("/transition".equals(path))db.transition(id,Store.Status.valueOf(f.getOrDefault("status","")),f.get("rationale"));
                else db.evidence(id,f.get("reference"),f.get("note"));
                redirect(ex,"/case?id="+id);return;
            }
            respond(ex,404,"Not found");
        }catch(IllegalArgumentException|NullPointerException e){respond(ex,400,layout("<h1>Invalid request</h1><p>"+h(e.getMessage()==null?"Missing field":e.getMessage())+"</p><a href='/'>Return to queue</a>"));}
        catch(SQLException e){System.err.println("Database operation failed: "+e.getClass().getSimpleName());respond(ex,500,"Database operation failed.");}
        finally{ex.close();}
    }
    // Port zero is reserved for test harnesses; production CLI requires a named port.
    static HttpServer bind(Store store,int port)throws IOException{
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),16);
        App app=new App(store,server.getAddress().getPort());
        server.createContext("/",app::handle);
        return server;
    }
    public static void main(String[] args)throws Exception{
        Path path=Path.of(args.length>0?args[0]:"incidents.db");int port=args.length>1?Integer.parseInt(args[1]):8080;
        if(port<1024||port>65535)throw new IllegalArgumentException("Use a port between 1024 and 65535");
        HttpServer server=bind(new Store(path),port);
        server.setExecutor(Executors.newFixedThreadPool(4));server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(()->server.stop(1)));
        System.out.println("Open http://127.0.0.1:"+port+" (local-only)");
    }
}
