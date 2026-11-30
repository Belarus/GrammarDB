package org.alex73.grammardb.utils;

import org.alex73.grammardb.FormsReadyFilter;
import org.alex73.grammardb.GrammarDB2;
import org.alex73.grammardb.StressUtils;
import org.alex73.grammardb.structures.Form;
import org.alex73.grammardb.structures.Variant;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.*;

/**
 * Экспартуе спіс слоў для spell checker.
 */
@Mojo(name = "export-spell-checker", defaultPhase = LifecyclePhase.COMPILE)
public class ExportSpellChecker extends AbstractMojo {
    static final ThreadLocal<Collator> BE_THREAD_LOCAL = ThreadLocal.withInitial(() -> Collator.getInstance(Locale.forLanguageTag("be")));

    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    MavenProject project;

    @Parameter(property = "xmlDataDir", required = true)
    String xmlDataDir;
    @Parameter(property = "textOutputFile2008", required = true)
    String textOutputFile2008;
    @Parameter(property = "textOutputFile2008withStress", required = true)
    String textOutputFile2008withStress;
    @Parameter(property = "textOutputFileAll", required = false)
    String textOutputFileAll;

    public void execute() throws MojoExecutionException, MojoFailureException {
        try {
            run();
        } catch (Exception ex) {
            throw new MojoFailureException(ex);
        }
    }

    private void run() throws Exception {
        GrammarDB2 db = GrammarDB2.initializeFromDir(Path.of(xmlDataDir).toAbsolutePath().toString());

        Set<String> list2008stressed = new HashSet<>();
        Set<String> allWordsStressed = new HashSet<>();

        System.out.println("Збор слоў для праверкі правапісу...");
        db.getAllParadigms().forEach(p -> {
            for (Variant v : p.getVariant()) {
                for (Form f : v.getForm()) {
                    if (!f.getValue().isEmpty()) {
                        allWordsStressed.add(f.getValue());
                    }
                }
                List<Form> fsSpell = FormsReadyFilter.getAcceptedForms(FormsReadyFilter.MODE.SPELL, p, v);
                if (fsSpell != null) {
                    for (Form f : fsSpell) {
                        list2008stressed.add(f.getValue());
                    }
                }
            }
        });

        System.out.println("Апрацоўка спісаў...");
        duplicateU(list2008stressed);
        duplicateU(allWordsStressed);
        System.out.println("Сартаванне спісаў...");

        String[] list2008uniqStressed = list2008stressed.toArray(new String[list2008stressed.size()]);
        Arrays.parallelSort(list2008uniqStressed, (a, b) -> BE_THREAD_LOCAL.get().compare(a, b));

        String[] list2008uniqUnstressed = list2008stressed.stream().map(w -> StressUtils.unstress(w)).distinct().toArray(String[]::new);
        Arrays.parallelSort(list2008uniqUnstressed, (a, b) -> BE_THREAD_LOCAL.get().compare(a, b));

        String[] allWordsUniqUnstressed = allWordsStressed.stream().map(w -> StressUtils.unstress(w)).distinct().toArray(String[]::new);
        Arrays.parallelSort(allWordsUniqUnstressed, (a, b) -> BE_THREAD_LOCAL.get().compare(a, b));

        Path out = Path.of(textOutputFile2008);
        Path outStress = Path.of(textOutputFile2008withStress);
        Path all = Path.of(textOutputFileAll);
        Files.createDirectories(out.getParent());
        Files.createDirectories(outStress.getParent());
        Files.createDirectories(all.getParent());
        Files.write(out, Arrays.asList(list2008uniqUnstressed));
        Files.write(outStress, Arrays.asList(list2008uniqStressed));
        Files.write(all, Arrays.asList(allWordsUniqUnstressed));
    }

    static void duplicateU(Set<String> words) {
        for (String w : new ArrayList<>(words)) {
            if (w.startsWith("у") && !w.startsWith("у" + GrammarDB2.pravilny_nacisk)) {
                // пачынаецца з ненаціскнога "у", дадаем варыянт з "ў"
                String neww = "ў" + w.substring(1);
                words.add(neww);
            }
        }
    }
}
