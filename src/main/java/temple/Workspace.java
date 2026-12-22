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
                 @NotBlank @Size(min=10,max=128) String password, String name, boolean listed) {}
    record Account(long id, String name) {}

    @PostMapping("/session")
    Account login(@Valid @RequestBody Login input, HttpServletRequest request) {
        String email = input.email.toLowerCase(Locale.ROOT);
        if (input.name != null) {
            if (input.name.isBlank() || input.name.length()>100)
                throw new ResponseStatusException(BAD_REQUEST,"Enter a temple name");
            try {
                long id = java.util.concurrent.ThreadLocalRandom.current().nextLong(100000000000L,900000000000L);
                if (db.queryForObject("select exists(select 1 from items where temple=? union all select 1 from orders where temple=?)",Boolean.class,id,id))
                    throw new ResponseStatusException(CONFLICT,"Retry registration");
                db.update("insert into workspaces(id,name,email,password_hash,listed) values(?,?,?,?,?)",id,
                        input.name.strip(),email,encoder.encode(input.password),input.listed);
            } catch (org.springframework.dao.DuplicateKeyException e) {
                throw new ResponseStatusException(CONFLICT,"Email already registered");
            }
        }
        var rows=db.queryForList("select * from workspaces where email=?",email);
        if (rows.isEmpty() || !encoder.matches(input.password,(String)rows.get(0).get("password_hash")))
            throw new ResponseStatusException(UNAUTHORIZED,"Invalid email or password");
        var account=new Account((long)rows.get(0).get("id"),(String)rows.get(0).get("name"));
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
    List<Account> directory() {
        return db.query("select id,name from workspaces where listed order by name,id",
                (rs,n)->new Account(rs.getLong(1),rs.getString(2)));
    }

    @Override public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/images/**").addResourceLocations("classpath:/static/images/")
                .setCacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(365))
                        .cachePublic().immutable());
    }

    @GetMapping("/public/{id}")
    Account publicTemple(@PathVariable long id) {
        return db.query("select name from workspaces where id=?",
                (rs,n)->new Account(id,rs.getString(1)),id).stream().findFirst()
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
                if (pattern.endsWith("/items") && method.equals("GET")
                        || pattern.endsWith("/orders") && method.equals("POST")) {
                    publicTemple(id);
                    return true;
                }
                if (!(current(req) instanceof Account a) || a.id!=id)
                    throw new ResponseStatusException(FORBIDDEN,"Sign in to this temple");
                return true;
            }
        }).excludePathPatterns("/images/**");
    }
}
