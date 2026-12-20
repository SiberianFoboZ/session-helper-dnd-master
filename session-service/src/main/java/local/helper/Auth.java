package local.helper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1/auth")
class Auth {
    record Identity(String email,String login) {}
    record Account(UUID id,String email,String login) {}
    record Confirmation(String code) {}
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final String ACCOUNT="account", PENDING="pending";

    private static class Challenge {
        final Identity identity;
        final Instant expires=Instant.now().plusSeconds(600);
        final String code=String.format(Locale.ROOT,"%06d",RANDOM.nextInt(1_000_000));
        int attempts=5;

        Challenge(Identity identity) {this.identity=identity;}

        synchronized boolean accept(String input) {
            if(attempts<=0 || !Instant.now().isBefore(expires)) return false;
            attempts--;
            if(!code.equals(input)) return false;
            attempts=0;
            return true;
        }
    }

    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final MailSender mail;
    private final Optional<Account> localAccount;
    private final String from,host,legacy;

    Auth(JdbcTemplate db,TransactionTemplate tx,Optional<Account> localAccount,
         Optional<MailSender> mail,@Value("${mail.from:}") String from,
         @Value("${spring.mail.host:}") String host,@Value("${legacy.owner.email:}") String legacy) {
        this.db=db;
        this.tx=tx;
        this.localAccount=localAccount;
        this.mail=mail.orElse(null);
        this.from=from;
        this.host=host;
        this.legacy=legacy.strip();
    }

    private Account account(HttpServletRequest request) {
        if(localAccount.isPresent()) return localAccount.get();
        HttpSession session=request.getSession(false);
        return session==null?null:(Account)session.getAttribute(ACCOUNT);
    }

    UUID current(HttpServletRequest request) {
        var account=account(request);
        return account==null?null:account.id;
    }

    @GetMapping("/me")
    Map<String,?> me(HttpServletRequest request) {
        if(localAccount.isPresent()) return Map.of("account",localAccount.get(),"local",true);
        var account=account(request);
        return account==null?Map.of():Map.of("account",account);
    }

    @GetMapping("/scope")
    List<UUID> scope(HttpServletRequest request) {
        UUID id=current(request);
        if(id==null)throw new ResponseStatusException(UNAUTHORIZED);
        return db.queryForList("SELECT id FROM campaign WHERE owner_id=?",UUID.class,id);
    }

    @GetMapping("/check")
    void check(HttpServletRequest request) {
        if(current(request)==null)throw new ResponseStatusException(UNAUTHORIZED);
    }

    @PostMapping("/code")
    void send(@RequestBody Identity form,HttpServletRequest request) {
        requireEmailMode();
        String email=Objects.toString(form.email,"").strip().toLowerCase(Locale.ROOT);
        String login=Objects.toString(form.login,"").strip();
        if(email.length()>254 || !email.matches("[a-z0-9_+.-]{1,64}@[a-z0-9.-]+\\.[a-z]{2,63}")
            || !login.matches("[\\p{L}\\p{N}_.-]{2,48}"))
            throw new ResponseStatusException(BAD_REQUEST,"Проверьте адрес и логин из 2–48 букв, цифр или символов _ . -");
        if(mail==null||host.isBlank()||from.isBlank())
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"Отправка почты не настроена. Укажите SMTP в .env.");
        var challenge=new Challenge(new Identity(email,login));
        tx.executeWithoutResult(status->{
            db.execute("SELECT pg_advisory_xact_lock(580210)");
            db.update("DELETE FROM mail_limit WHERE sent_at<=now()-interval '1 minute'");
            if(db.queryForObject("SELECT count(*) FROM mail_limit",Integer.class)>=30 ||
                db.update("INSERT INTO mail_limit VALUES(?,now()) ON CONFLICT DO NOTHING",email)==0)
                throw new ResponseStatusException(TOO_MANY_REQUESTS,"Повторите запрос через минуту.");
        });
        var message=new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("За ширмой · Код входа");
        message.setText("Ваш код входа в журнал мастера — "+challenge.code+
            "\nКод действует 10 минут. Никому его не сообщайте.\nЕсли вы не запрашивали вход, проигнорируйте письмо.");
        try {
            mail.send(message);
        } catch(MailException ex) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"Не удалось отправить письмо. Проверьте настройки SMTP.");
        }
        request.getSession().setAttribute(PENDING,challenge);
    }

    @PostMapping("/verify")
    Account verify(@RequestBody Confirmation form,HttpServletRequest request) {
        requireEmailMode();
        var session=request.getSession(false);
        var pending=session==null?null:(Challenge)session.getAttribute(PENDING);
        if(pending==null || !pending.accept(form.code))
            throw new ResponseStatusException(UNAUTHORIZED,"Код неверен, устарел или исчерпаны попытки.");
        session.removeAttribute(PENDING);
        var identity=pending.identity;
        var account=tx.execute(status->{
            db.update("INSERT INTO account(id,email,login) VALUES(?,?,?) ON CONFLICT(email) DO NOTHING",
                UUID.randomUUID(),identity.email,identity.login);
            var user=db.queryForObject("SELECT * FROM account WHERE email=? FOR UPDATE",
                (rs,n)->new Account(rs.getObject("id",UUID.class),identity.email,rs.getString("login")),identity.email);
            if(!user.login.equalsIgnoreCase(identity.login))
                throw new ResponseStatusException(CONFLICT,"Для этой почты указан другой логин. Запросите новый код с вашим логином.");
            if(identity.email.equalsIgnoreCase(legacy)) {
                // A legacy active game must not block the owner from signing in to finish a newer one.
                db.update("""
                    UPDATE campaign c SET owner_id=? WHERE owner_id IS NULL AND NOT (
                        EXISTS (SELECT FROM game_session WHERE campaign_id=c.id AND status='ACTIVE')
                        AND EXISTS (SELECT FROM game_session WHERE owner_id=? AND status='ACTIVE'))
                    """,user.id,user.id);
                db.update("""
                    UPDATE game_session SET owner_id=? WHERE owner_id IS NULL
                    AND campaign_id IN (SELECT id FROM campaign WHERE owner_id=?)
                    """,user.id,user.id);
            }
            return user;
        });
        request.changeSessionId();
        session.setAttribute(ACCOUNT,account);
        return account;
    }

    @PostMapping("/logout")
    void logout(HttpServletRequest request) {
        requireEmailMode();
        var session=request.getSession(false);
        if(session!=null)session.invalidate();
    }

    private void requireEmailMode() {
        if(localAccount.isPresent()) throw new ResponseStatusException(NOT_FOUND,"В локальном режиме вход по почте отключён");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> error(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",Objects.toString(e.getReason(),"Требуется вход")));
    }
}
