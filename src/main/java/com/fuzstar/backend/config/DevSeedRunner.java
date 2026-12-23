package com.fuzstar.backend.config;

import com.fuzstar.backend.ecosystem.mapper.CommunityClubMapper;
import com.fuzstar.backend.ecosystem.model.CommunityClub;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Optional local development seed data for React frontend integration.
 * Enabled only with profile 'dev' and property 'fuzzstar.seed.enabled=true'.
 */
@Component
@Profile("dev")
@ConditionalOnProperty(name = "fuzzstar.seed.enabled", havingValue = "true")
public class DevSeedRunner implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(DevSeedRunner.class);

    private final UserMapper userMapper;
    private final CommunityClubMapper clubMapper;
    private final PasswordEncoder passwordEncoder;

    public DevSeedRunner(UserMapper userMapper,
                         CommunityClubMapper clubMapper,
                         PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.clubMapper = clubMapper;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        User demo = userMapper.findByUsernameActive("demo_fox");
        if (demo == null) {
            OffsetDateTime now = OffsetDateTime.now();
            demo = new User();
            demo.setUsername("demo_fox");
            demo.setNickname("Demo Fox");
            demo.setEmail("demo_fox@fuzzstar.local");
            demo.setEmailVerified(true);
            demo.setPasswordHash(passwordEncoder.encode("DevSeed#2026"));
            demo.setBio("Local dev seed account for frontend testing.");
            demo.setPronouns("they/them");
            demo.setRegion("Shanghai");
            demo.setCreatorRoles(List.of("FURRY", "FURSUITER"));
            demo.setInterestTags(List.of("fox", "fursuit"));
            demo.setShowBirthday(false);
            demo.setExternalLinks("[]");
            demo.setStatus("ACTIVE");
            demo.setSecurityVersion(1);
            demo.setRole("USER");
            demo.setLastLoginAt(now);
            demo.setCreatedAt(now);
            demo.setUpdatedAt(now);
            userMapper.insert(demo);
            log.info("Seeded dev user 'demo_fox'");
        }
        Long clubCount = clubMapper.selectCount(null);
        if (clubCount == null || clubCount == 0) {
            CommunityClub club = new CommunityClub();
            club.setSlug("snow-leopard-club");
            club.setName("Snow Leopard Club");
            club.setDescription("Non-commercial snow leopard art & fursuit showcase club.");
            club.setCategory("SPECIES");
            club.setOwnerId(demo.getId());
            club.setMemberCount(1);
            club.setCreatedAt(OffsetDateTime.now());
            clubMapper.insert(club);
            log.info("Seeded dev club 'snow-leopard-club'");
        }
    }
}
