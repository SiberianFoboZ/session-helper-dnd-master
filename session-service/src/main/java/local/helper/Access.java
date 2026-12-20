package local.helper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.*;

@Component
class Access implements WebMvcConfigurer, HandlerInterceptor {
    private static final String ACCOUNT = Access.class.getName();
    private final JdbcTemplate db;

    private final Auth auth;

    Access(JdbcTemplate db,Auth auth) { this.db=db; this.auth=auth; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/v1/**");
    }

    static UUID user() {
        return Objects.requireNonNull((UUID) RequestContextHolder.currentRequestAttributes()
            .getAttribute(ACCOUNT,RequestAttributes.SCOPE_REQUEST));
    }

    @Override
    public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) {
        response.setHeader("Cache-Control","no-store");
        String site=request.getHeader("Sec-Fetch-Site");
        if (site!=null && !site.equals("same-origin") && !site.equals("none")) {
            response.setStatus(403);
            return false;
        }
        String pattern=String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if (pattern.startsWith("/api/v1/auth/")) return true;
        UUID owner=auth.current(request);
        if (owner==null) {
            response.setStatus(401);
            return false;
        }
        request.setAttribute(ACCOUNT,owner);
        var vars=(Map<?,?>)request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        Object campaign=vars.get("campaign");
        Object session=pattern.startsWith("/api/v1/sessions/")?vars.get("id"):null;
        if(campaign==null && session==null) return true;
        String query=campaign!=null
            ?"SELECT EXISTS(SELECT FROM campaign WHERE id=? AND owner_id=?)"
            :"SELECT EXISTS(SELECT FROM game_session WHERE id=? AND owner_id=?)";
        try {
            UUID id=UUID.fromString((campaign!=null?campaign:session).toString());
            if(Boolean.TRUE.equals(db.queryForObject(query,Boolean.class,id,owner)))return true;
        } catch(IllegalArgumentException ignored) {}
        response.setStatus(404);
        return false;
    }
}
