package temple;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
class Workspace implements WebMvcConfigurer {
    private final JdbcTemplate db;
    private final Pbkdf2PasswordEncoder encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    Workspace(JdbcTemplate db) { this.db = db; }

    record Login(@NotBlank @Email @Size(max=254) String email,
                 @NotBlank @Size(min=10,max=128) String password, String name,
                 boolean listed, String staffName, String locality) {}
    record Account(long id, String name, String staffName, String locality) {}
    record Temple(long id, String name, String locality) {}

    private String required(String value,String field){
        if(value==null || value.isBlank() || value.length()>100)
            throw new ResponseStatusException(BAD_REQUEST,"Enter a valid "+field);
        return value.strip().replaceAll("(?U)\\s+"," ");
    }

    private String templeKey(String name,String locality){
        String normalized=name.toLowerCase(Locale.ROOT);
        return normalized.length()+":"+normalized+locality.toLowerCase(Locale.ROOT);
    }

    record Profile(String staffName,String locality) {}

    @PostMapping("/profile")
    Account complete(@RequestBody Profile input,HttpServletRequest request){
        if(!(current(request) instanceof Account a))
            throw new ResponseStatusException(FORBIDDEN,"Sign in required");
        String staff=required(input.staffName,"staff name");
        String locality=required(input.locality,"temple locality");
        try {
            if(db.update("update workspaces set staff_name=?,locality=?,temple_key=? where id=? and temple_key is null",
                    staff,locality,templeKey(required(a.name,"temple name"),locality),a.id)!=1)
                throw new ResponseStatusException(CONFLICT,"Profile already completed");
        } catch(org.springframework.dao.DuplicateKeyException ex){
            throw new ResponseStatusException(CONFLICT,"Temple already registered in this locality");
        }
        var account=new Account(a.id,a.name,staff,locality);
        request.getSession().setAttribute("account",account);
        return account;
    }

    @PostMapping("/registrations")
    Temple register(@Valid @RequestBody Login input) {
        String name=required(input.name,"temple name");
        String staff=required(input.staffName,"staff name");
        String locality=required(input.locality,"temple locality");
        String key=templeKey(name,locality);
        long id=java.util.concurrent.ThreadLocalRandom.current().nextLong(100000000000L,900000000000L);
        if (db.queryForObject("select exists(select 1 from items where temple=? union all select 1 from orders where temple=?)",Boolean.class,id,id))
            throw new ResponseStatusException(CONFLICT,"Retry registration");
        try {
            db.update("""
                insert into workspaces(id,name,email,password_hash,listed,staff_name,locality,temple_key)
                values(?,?,?,?,?,?,?,?)
                """,id,name,input.email.toLowerCase(Locale.ROOT),encoder.encode(input.password),
                input.listed,staff,locality,key);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new ResponseStatusException(CONFLICT,"This temple and locality or staff email is already registered");
        }
        return new Temple(id,name,locality);
    }

    @PostMapping("/session")
    Account login(@Valid @RequestBody Login input, HttpServletRequest request) {
        String email = input.email.toLowerCase(Locale.ROOT);
        if (input.name != null) register(input);
        var rows=db.queryForList("select * from workspaces where email=?",email);
        if (rows.isEmpty() || !encoder.matches(input.password,(String)rows.get(0).get("password_hash")))
            throw new ResponseStatusException(UNAUTHORIZED,"Invalid email or password");
        var account=new Account((long)rows.get(0).get("id"),(String)rows.get(0).get("name"),
                (String)rows.get(0).get("staff_name"),(String)rows.get(0).get("locality"));
        request.getSession().invalidate();
        request.getSession().setAttribute("account",account);
        return account;
    }

    @GetMapping("/session")
    Object current(HttpServletRequest request) {
        var session=request.getSession(false);
        return session==null ? Map.of() : session.getAttribute("account");
    }

    @DeleteMapping("/session")
    void logout(HttpServletRequest request) { request.getSession().invalidate(); }

    @GetMapping("/public")
    List<Temple> directory() {
        return db.query("select id,name,locality from workspaces where listed order by name,id",
                (rs,n)->new Temple(rs.getLong(1),rs.getString(2),rs.getString(3)));
    }

    @Override public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/images/**").addResourceLocations("classpath:/static/images/")
                .setCacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(365))
                        .cachePublic().immutable());
    }

    @GetMapping("/public/{id}")
    Temple publicTemple(@PathVariable long id) {
        return db.query("select name,locality from workspaces where id=?",
                (rs,n)->new Temple(id,rs.getString(1),rs.getString(2)),id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"Temple not found"));
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) {
                res.setHeader("Cache-Control","no-store");
                String pattern=String.valueOf(req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
                String method=req.getMethod();
                if (!method.equals("GET") && !"1".equals(req.getHeader("X-Prasadam")))
                    throw new ResponseStatusException(FORBIDDEN,"Missing request header");
                if (!pattern.startsWith("/temples/")) return true;
                var vars=(Map<?,?>)req.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
                long id=Long.parseLong(vars.get("temple").toString());
                Object identity=current(req);
                if (method.equals("GET") && (pattern.endsWith("/items") || pattern.endsWith("/slots"))) {
                    publicTemple(id);
                    return true;
                }
                if(identity instanceof Portal.User u){
                    if(u.role().equals("DEVOTEE") && method.equals("POST") && pattern.endsWith("/orders")){
                        publicTemple(id);
                        return true;
                    }
                    if(u.role().equals("STAFF") && Objects.equals(u.id(),id)
                            && (pattern.contains("/items") || pattern.contains("/orders") || pattern.contains("/tokens")))return true;
                }
                if (!(current(req) instanceof Account a) || a.id!=id)
                    throw new ResponseStatusException(FORBIDDEN,"Sign in to this temple");
                return true;
            }
        }).excludePathPatterns("/images/**");
    }
}
