package temple;

import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class Portal {
    final JdbcTemplate db;
    final Workspace workspace;
    final HttpServletRequest request;
    private final Pbkdf2PasswordEncoder encoder=Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String adminEmail, adminHash;

    Portal(JdbcTemplate db, Workspace workspace, HttpServletRequest request,
           @Value("${PRASADAM_ADMIN_EMAIL:}") String email,
           @Value("${PRASADAM_ADMIN_PASSWORD:}") String password){
        this.db=db;
        this.workspace=workspace;
        this.request=request;
        adminEmail=email;
        adminHash=password.length()>=12 ? encoder.encode(password):null;
    }

    record User(UUID uid,String role,Long id,String name,String phone,String templeName){}
    record Person(@NotBlank @Size(max=100) String name,@NotBlank @Email @Size(max=254) String email,
                  @NotBlank @Pattern(regexp="[0-9]{10}") String phone,
                  @NotBlank @Size(min=10,max=128) String password){}
    record Credentials(@NotBlank @Email String email,@NotBlank @Size(max=128) String password,
                       @NotBlank String role){}

    Object current(){return workspace.current(request);}
    User devotee(){
        if(current() instanceof User u && u.role.equals("DEVOTEE"))return u;
        throw new ResponseStatusException(FORBIDDEN,"Devotee sign-in required");
    }

    void log(long temple,String action,String detail){
        String actor=current() instanceof User u ? u.role+" "+u.uid : "ADMIN "+temple;
        db.update("insert into activity(temple,actor,action_name,detail) values(?,?,?,?)",temple,actor,action,detail);
    }

    private User create(Person p,Long temple){
        UUID id=UUID.randomUUID();
        try{
            db.update("insert into people values(?,?,?,?,?,?)",id,p.name.strip(),p.email.toLowerCase(Locale.ROOT),
                    p.phone,encoder.encode(p.password),temple);
        }catch(DuplicateKeyException e){
            throw new ResponseStatusException(CONFLICT,"Email or temple staff account already exists");
        }
        return new User(id,temple==null?"DEVOTEE":"STAFF",temple,p.name.strip(),p.phone,null);
    }

    User enter(User u){
        request.getSession().invalidate();
        request.getSession().setAttribute("account",u);
        return u;
    }

    @PostMapping("/devotees")
    User signup(@Valid @RequestBody Person p){return enter(create(p,null));}

    @PostMapping("/temples/{temple}/staff")
    @org.springframework.transaction.annotation.Transactional
    User staff(@PathVariable long temple,@Valid @RequestBody Person p){
        User user=create(p,temple);
        log(temple,"STAFF_CREATED",user.name+" "+user.uid);
        return user;
    }

    @PostMapping("/access")
    User login(@Valid @RequestBody Credentials c){
        if(c.role.equals("SUPER") && adminHash!=null && adminEmail.equalsIgnoreCase(c.email)
                && encoder.matches(c.password,adminHash))
            return enter(new User(null,"SUPER",null,"Super admin",null,null));
        var rows=db.queryForList("""
            select p.*,w.name as temple_name from people p left join workspaces w on w.id=p.staff_temple
            where p.email=?
            """,c.email.toLowerCase(Locale.ROOT));
        if(!rows.isEmpty()){
            var row=rows.get(0);
            Long t=(Long)row.get("staff_temple");
            String role=t==null?"DEVOTEE":"STAFF";
            if(role.equals(c.role) && encoder.matches(c.password,(String)row.get("password_hash")))
                return enter(new User((UUID)row.get("id"),role,t,(String)row.get("full_name"),
                        (String)row.get("phone"),(String)row.get("temple_name")));
        }
        throw new ResponseStatusException(UNAUTHORIZED,"Check account type, email and password");
    }

    @GetMapping("/bookings")
    List<Map<String,Object>> history(){
        return db.queryForList("""
            select o.*,w.name as temple_name from orders o join workspaces w on w.id=o.temple
            where devotee=? order by placed_at desc
            """,devotee().uid);
    }

    record Reference(@NotBlank @Pattern(regexp="[A-Za-z0-9-]{6,60}") String reference){}
    @PostMapping("/bookings/{id}/reference")
    void reference(@PathVariable UUID id,@Valid @RequestBody Reference input){
        try{
            if(db.update("""
                update orders set payment='REVIEW',payment_ref=?
                where id=? and devotee=? and payment='PREPAY' and status='CONFIRMED'
                """,input.reference.toUpperCase(Locale.ROOT),id,devotee().uid)!=1)
                throw new ResponseStatusException(CONFLICT,"Cannot submit this payment");
        }catch(DuplicateKeyException e){throw new ResponseStatusException(CONFLICT,"Reference already submitted");}
    }

    record Payee(@NotBlank @Size(max=100) @Pattern(regexp="[a-zA-Z0-9._-]+@[a-zA-Z0-9.-]+") String upi){}
    @PostMapping("/temples/{temple}/payee")
    @org.springframework.transaction.annotation.Transactional
    void payee(@PathVariable long temple,@Valid @RequestBody Payee input){
        db.update("update workspaces set upi=? where id=?",input.upi,temple);
        log(temple,"PAYEE",input.upi);
    }

    @GetMapping(value="/ticket/{id}",produces="image/png")
    byte[] qr(@PathVariable UUID id) throws Exception {
        var rows=db.queryForList("select token from orders where id=? and devotee=?",Long.class,id,devotee().uid);
        if(rows.isEmpty())throw new ResponseStatusException(NOT_FOUND,"Booking not found");
        var matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(id+"/"+rows.get(0),
            com.google.zxing.BarcodeFormat.QR_CODE,240,240);
        var out=new java.io.ByteArrayOutputStream();
        com.google.zxing.client.j2se.MatrixToImageWriter.writeToStream(matrix,"PNG",out);
        return out.toByteArray();
    }
}
