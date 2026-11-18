package work.osmosis.gold.web;

import static org.assertj.core.api.Assertions.assertThat;

import eu.osmosis.auth.core.PublicEndpoint;
import eu.osmosis.auth.core.RequiresPrivilege;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Walks every handler the app registers: each says who may use it, and says what this table expects, so
 * a route cannot quietly become public or change privilege. A new endpoint must be added here.
 */
@SpringBootTest(properties = {"SSO_SIGNING_KEY=" + TestCookies.KEY,
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};DB_CLOSE_DELAY=-1",
        "management.server.port=0",
        "gold.data-dir=build/test-data",
        // Nothing listens here, so the background check never reaches Facebook from a test.
        "gold.facebook.page-url=http://127.0.0.1:9/",
        // ...and osmosis-auth is never reachable: only the owner, who needs no lookup, gets in.
        "osmosis.auth.lookup-url=http://127.0.0.1:9/api/me"
})
class EveryEndpointDeclaresAPrivilegeTest {

    static final Map<String, String> EXPECTED = Map.of(
            "GET /api/prices", "public",
            "GET /api/image/{id}", "public",
            "GET /api/purchases", "gold:view",
            "POST /api/purchases", "gold:edit",
            "PUT /api/purchases/{id}", "gold:edit",
            "DELETE /api/purchases/{id}", "gold:edit",
            "GET /api/csrf", "gold:*",
            "GET /mine", "gold:*");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void everyHandlerCarriesAPrivilegeOrIsPublic() {
        Map<String, String> found = new TreeMap<>();
        List<String> undeclared = new ArrayList<>();
        mappings.getHandlerMethods().forEach((info, hm) -> {
            String type = hm.getBeanType().getName();
            // Spring's error page, version-core's /version (public) and auth-core's /osmosis/me
            // (any gold privilege) are decided by the library itself.
            if (type.startsWith("org.springframework.") || type.equals("eu.osmosis.version.core.VersionController")
                    || type.equals("eu.osmosis.auth.core.OsmosisMeController")) return;
            String rule = declared(hm);
            for (String route : routes(info)) {
                if (rule == null) undeclared.add(route + " " + type + "#" + hm.getMethod().getName());
                else found.put(route, rule);
            }
        });
        assertThat(undeclared).as("handlers with neither @RequiresPrivilege nor @PublicEndpoint").isEmpty();
        assertThat(found).isEqualTo(new TreeMap<>(EXPECTED));
    }

    /** The method's own annotation, else its class's; {@code null} when there is none. */
    static String declared(HandlerMethod hm) {
        RequiresPrivilege m = hm.getMethodAnnotation(RequiresPrivilege.class);
        if (m != null) return String.join("|", m.value());
        if (hm.hasMethodAnnotation(PublicEndpoint.class)) return "public";
        RequiresPrivilege c = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RequiresPrivilege.class);
        if (c != null) return String.join("|", c.value());
        if (AnnotatedElementUtils.hasAnnotation(hm.getBeanType(), PublicEndpoint.class)) return "public";
        return null;
    }

    static List<String> routes(RequestMappingInfo info) {
        List<String> out = new ArrayList<>();
        var methods = info.getMethodsCondition().getMethods();
        for (String path : info.getPatternValues()) {
            if (methods.isEmpty()) out.add("ANY " + path);
            for (var m : methods) out.add(m.name() + " " + path);
        }
        return out;
    }
}
