package io.jam.config;

/**
 * Directory-skill (SKILL.md) loading: root directory to scan and how strictly frontmatter
 * violations are treated. Lenient mode degrades community skills instead of rejecting them.
 */
public class SkillsConfig {

    /** Skill root directory; empty disables directory skills. */
    public String root = "";
    /** 'lenient' (default) degrades violations with warnings; 'strict' rejects per the spec. */
    public String mode = "lenient";
}
