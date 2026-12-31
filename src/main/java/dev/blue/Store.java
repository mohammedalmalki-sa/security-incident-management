package dev.blue;

import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.time.Instant;

final class Store {
    enum Severity { LOW, MEDIUM, HIGH, CRITICAL }
    enum Status { OPEN, TRIAGED, INVESTIGATING, CONTAINED, CLOSED }
    record Incident(long id, String title, Severity severity, Status status, String summary, String created, String updated) {}
    record Audit(String time, String action, String details) {}
    private final String url;
    Store(Path path) throws SQLException {
        url = "jdbc:sqlite:" + path.toAbsolutePath();
        try (Connection c = open(); Statement s = c.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("""
                CREATE TABLE IF NOT EXISTS incidents(
                  id INTEGER PRIMARY KEY, title TEXT NOT NULL,
                  severity TEXT NOT NULL CHECK(severity IN ('LOW','MEDIUM','HIGH','CRITICAL')),
                  status TEXT NOT NULL CHECK(status IN ('OPEN','TRIAGED','INVESTIGATING','CONTAINED','CLOSED')),
                  summary TEXT NOT NULL, created TEXT NOT NULL, updated TEXT NOT NULL
                )
                """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS audit(
                  id INTEGER PRIMARY KEY, incident_id INTEGER NOT NULL REFERENCES incidents(id),
                  time TEXT NOT NULL, action TEXT NOT NULL, details TEXT NOT NULL
                )
                """);
            s.execute("CREATE INDEX IF NOT EXISTS idx_audit_incident ON audit(incident_id,id)");
        }
    }
    private Connection open() throws SQLException {
        Connection c=DriverManager.getConnection(url);
        try(Statement s=c.createStatement()){s.execute("PRAGMA foreign_keys=ON");s.execute("PRAGMA busy_timeout=3000");}
        return c;
    }
    static String text(String value,int max,String field) {
        if(value==null || value.isBlank() || value.length()>max) throw new IllegalArgumentException(field+" must contain 1–"+max+" characters");
        return value.strip();
    }
    private static void audit(Connection c,long id,String action,String details)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("INSERT INTO audit(incident_id,time,action,details) VALUES(?,?,?,?)")){
            p.setLong(1,id); p.setString(2,Instant.now().toString());p.setString(3,action);p.setString(4,details);p.executeUpdate();
        }
    }
    long create(String title,Severity severity,String summary)throws SQLException{
        title=text(title,120,"Title");summary=text(summary,4000,"Summary");
        try(Connection c=open()){
            c.setAutoCommit(false);
            try(PreparedStatement p=c.prepareStatement("INSERT INTO incidents(title,severity,status,summary,created,updated) VALUES(?,?,'OPEN',?,?,?)")){
                String now=Instant.now().toString();p.setString(1,title);p.setString(2,severity.name());p.setString(3,summary);p.setString(4,now);p.setString(5,now);p.executeUpdate();
                long id;try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT last_insert_rowid()")){r.next();id=r.getLong(1);}
                audit(c,id,"CREATED","Initial severity: "+severity);c.commit();return id;
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    static boolean allowed(Status from,Status to){
        return switch(from){
            case OPEN -> to==Status.TRIAGED;
            case TRIAGED -> to==Status.INVESTIGATING || to==Status.CLOSED;
            case INVESTIGATING -> to==Status.CONTAINED || to==Status.CLOSED;
            case CONTAINED -> to==Status.CLOSED || to==Status.INVESTIGATING;
            case CLOSED -> to==Status.TRIAGED;
        };
    }
    void transition(long id,Status target,String rationale)throws SQLException{
        rationale=text(rationale,2000,"Rationale");
        try(Connection c=open()){
            c.setAutoCommit(false);
            try{
                Incident before=get(c,id);
                if(!allowed(before.status(),target))throw new IllegalArgumentException("Invalid status transition");
                try(PreparedStatement p=c.prepareStatement("UPDATE incidents SET status=?,updated=? WHERE id=? AND status=?")){
                    p.setString(1,target.name());p.setString(2,Instant.now().toString());p.setLong(3,id);p.setString(4,before.status().name());
                    if(p.executeUpdate()!=1)throw new SQLException("Case changed concurrently; retry");
                }
                audit(c,id,"STATUS_CHANGED",before.status()+" -> "+target+" | "+rationale);c.commit();
            }catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    void evidence(long id,String reference,String note)throws SQLException{
        reference=text(reference,300,"Evidence reference");note=text(note,2000,"Evidence note");
        try(Connection c=open()){
            c.setAutoCommit(false);
            try{get(c,id);audit(c,id,"EVIDENCE_RECORDED",reference+" | "+note);c.commit();}
            catch(SQLException|RuntimeException e){c.rollback();throw e;}
        }
    }
    private static Incident read(ResultSet r)throws SQLException{
        return new Incident(r.getLong("id"),r.getString("title"),Severity.valueOf(r.getString("severity")),
                Status.valueOf(r.getString("status")),r.getString("summary"),r.getString("created"),r.getString("updated"));
    }
    private static Incident get(Connection c,long id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT * FROM incidents WHERE id=?")){
            p.setLong(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Case not found");return read(r);}
        }
    }
    Incident get(long id)throws SQLException{try(Connection c=open()){return get(c,id);}}
    List<Incident> list()throws SQLException{
        List<Incident> rows=new ArrayList<>();
        try(Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM incidents ORDER BY CASE severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END,id DESC LIMIT 500")){
            while(r.next())rows.add(read(r));
        }return rows;
    }
    long openCount()throws SQLException{
        try(Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT count(*) FROM incidents WHERE status<>'CLOSED'")){
            r.next();return r.getLong(1);
        }
    }
    List<Audit> audit(long id)throws SQLException{
        List<Audit> rows=new ArrayList<>();
        try(Connection c=open();PreparedStatement p=c.prepareStatement("SELECT time,action,details FROM audit WHERE incident_id=? ORDER BY id")){
            p.setLong(1,id);try(ResultSet r=p.executeQuery()){while(r.next())rows.add(new Audit(r.getString(1),r.getString(2),r.getString(3)));}
        }return rows;
    }
}
