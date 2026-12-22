package temple;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import static org.springframework.http.HttpStatus.FORBIDDEN;

@RestController
class FieldTeam {
    private final Workspace workspace;
    private final Operations operations;
    private final JdbcTemplate db;

    FieldTeam(Workspace workspace, Operations operations, JdbcTemplate db){
        this.workspace=workspace;
        this.operations=operations;
        this.db=db;
    }

    long member(HttpServletRequest req){
        if(workspace.current(req) instanceof Workspace.Account account)return account.id();
        throw new ResponseStatusException(FORBIDDEN,"Sign in required");
    }

    @GetMapping("/duties")
    List<Map<String,Object>> assignments(HttpServletRequest req){
        return db.queryForList("""
            select temple,name,duty from team join workspaces on workspaces.id=team.temple
            where member=?
            """,member(req));
    }

    String role(long temple,HttpServletRequest req){
        var roles=db.queryForList("select duty from team where temple=? and member=?",String.class,temple,member(req));
        if(roles.isEmpty())throw new ResponseStatusException(FORBIDDEN,"No field assignment");
        return roles.get(0);
    }

    @GetMapping("/field/{temple}/ops")
    Map<String,Object> field(@PathVariable long temple,HttpServletRequest req){
        boolean inspector=role(temple,req).equals("INSPECTOR");
        return Map.of("vendors",inspector?db.queryForList("select id,name,zone from vendors where temple=?",temple):List.of(),
            "zones",inspector?List.of():operations.zones(temple),
            "log",List.of(),"parcels",List.of(),"issues",List.of(),"forecast",List.of(),"lots",List.of(),"rates",List.of());
    }

    @PostMapping("/field/{temple}/ops/{kind}")
    Map<String,Object> record(@PathVariable long temple,@PathVariable String kind,
                              @RequestBody Map<String,String> body,HttpServletRequest req){
        String allowed=role(temple,req).equals("INSPECTOR")?"INSPECTION":"QUEUE";
        if(!allowed.equals(kind))throw new ResponseStatusException(FORBIDDEN,"Outside assigned duty");
        return operations.submit(temple,kind,body);
    }
}
