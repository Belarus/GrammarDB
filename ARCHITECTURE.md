# Архітэктура GrammarDB

**GrammarDB** (`io.github.belarus:linguistics.grammardb`) — граматычная база беларускай мовы, якая спалучае XML-сховішча марфалагічных парадыгм, Java-бібліятэкі для чытання, пошуку і праверкі дадзеных, Maven-канвееры зборкі рэлізаў і слоўнікаў праверкі правапісу, а таксама эксперыментальны Python-модуль (`tagger/`) для прадказання прапушчаных граматычных значэнняў.

---

## 1. Агляд кампанентаў і модуляў

Праект пабудаваны як шматмодульны Maven-праект (Java 17) з дадатковым Python-модулем:

| Модуль / Каталог | Maven `artifactId` / тып | Прызначэнне |
|---|---|---|
| `data/` | Дадзеныя (XML, спісы) | Асноўная база парадыгм, падзеленая па часцінах мовы і алфавіце, і спіс слоўнікаў `slouniki.list`. |
| `data-additional/` | Дапаможныя дадзеныя | Неапрацаваныя і дадатковыя матэрыялы (`custom-tlum/`, `temp/`). |
| `themes.txt` | Даведнік | Іерархічнае дрэва семантычных тэм для назоўнікаў, прыметнікаў, дзеясловаў і прыслоўяў. |
| `common/` | `linguistics.grammardb.common` | Агульныя ўтыліты апрацоўкі націскаў і складоў (`StressUtils`). |
| `reader/` | `linguistics.grammardb.reader` | Ядро: JAXB-мадэль (`Paradigm.xsd`), шматпаточны загрузчык (`GrammarDB2`), сартаванне/запіс (`GrammarDBSaver`), хуткі пошук (`GrammarFinder`), фільтрацыя (`FormsReadyFilter`) і дрэва тэгаў (`BelarusianTags`). |
| `checker/` | `linguistics.grammardb.checker` | Валідацыя XSD і лінгвістычных правілаў (`CheckGrammarDB`), Swing-інтэрфейс (`DbUtilUI`) і зборка `GrammarDB-check-jar-with-dependencies.jar`. |
| `compiler/` | `linguistics.grammardb.compiler` (`maven-plugin`) | Maven-плагін і CLI-ўтыліты экспарту (рэліз, праверка правапісу, LanguageTool, UniMorph, Parquet, Graphviz, Tagger). |
| `data-assembly/` | `linguistics.grammardb.data.cache` | Зборка праверанай версіі базы (`RELEASE-YYYYMM.zip`) і тэкставых слоўнікаў. |
| `spell-languagetool/` | `linguistics.grammardb.spell.languagetool` | Кампіляцыя бінарнага FSA-слоўніка `be_BY.dict` і пакаванне артэфакта для LanguageTool. |
| `tagger/` | Python (PyTorch / LightGBM) | Мадэлі машыннага навучання для аўтаматычнага запаўнення пазнак `X` у тэгах. |

### Граф залежнасцяў модуляў

```
common
  ▲
  │
reader ◄── checker
  ▲
  │
compiler (maven-plugin)
  ├──► data-assembly (выконвае export-database, export-spell-checker)
  └──► spell-languagetool (выконвае compile-lt-spell-checker на выхадзе data-assembly)
```

---

## 2. Мадэль дадзеных і сховішча (`data/`, `Paradigm.xsd`)

### 2.1. Структура XML-файлаў

Зыходная база захоўваецца ў `data/*.xml` і падзелена па часцінах мовы і дыяпазонах пачатковых літар лем (логіка разбіцця вызначана ў `GrammarDBSaver.getFileForParadigm`):

- `N1.xml`, `N2.xml`, `N3.xml` — агульныя назоўнікі (падзелены па першай літары лемы: да `к`, ад `к` да `р`, ад `р`);
- `NP.xml` — уласныя назоўнікі (тэг пачынаецца з `NP`);
- `A1.xml`, `A2.xml` — прыметнікі (падзел па мяжы літары `о`);
- `V.xml`, `P.xml`, `R.xml`, `S.xml`, `M.xml`, `C.xml`, `E.xml`, `I.xml`, `W.xml`, `Y.xml`, `Z.xml` — дзеясловы, дзеепрыметнікі, прыслоўі, займеннікі, лічэбнікі, злучнікі, часціцы, прыназоўнікі, прэдыкатывы, выклічнікі, пабочныя словы;
- `*_.xml` / `*__.xml` — файлы для нязменных або спецыфічных парадыгм без асобных форм ці са спецыяльнай пазнакай у тэгу.

### 2.2. Іерархія XSD (`reader/src/main/resources/xsd/Paradigm.xsd`)

На этапе зборкі `jaxb2-maven-plugin` генеруе Java-класы ў пакеце `org.alex73.grammardb.structures`:

```
Wordlist
 └── Paradigm (pdgId, lemma, tag, theme, govern, type, marked, options, regulation, todo, comment, meaning)
      ├── e          (паведамленні пра памылкі, дадаюцца сродкам праверкі)
      ├── Note       (нататкі)
      └── Variant (id [a-z], lemma, tag, slouniki, pravapis, type, rules, regulation, prystauki, zmienyFanietyki)
           ├── Note
           ├── Slounik (name, idx) [пазначана да выдалення]
           ├── Morph   (марфемны разбор)
           ├── Fan     (фанетычная транскрыпцыя, атрыбут s)
           └── Form (tag, type, slouniki, pravapis, options, govern, todo, comment)
```

Ключавыя асаблівасці мадэлі:
- **Поўны граматычны тэг формы** утвараецца канкатэнацыяй трох узроўняў: `Paradigm.tag + Variant.tag + Form.tag` (`SetUtils.tag(p, v, f)`).
- **Націск і апостраф**: у XML-файлах націск пазначаецца сімвалам `+`, а апостраф — `'`. Пры загрузцы `GrammarDB2.fix()` пераўтварае іх у камбінаваны акут (`\u0301`) і правільны апостраф (`\u02BC`), а пры захаванні `GrammarDBSaver.unfix()` вяртае `+` і `'`.
- **Метаданыя якасці і нарматыўнасці**:
  - `slouniki` — крыніцы паводле даведніка `data/slouniki.list` (напрыклад, `tsbm1984`, `sbm2012`, `dzsl2013`, `piskunou2012`);
  - `pravapis` — правапісныя нормы (`A1933`, `A1957`, `A2008`, `T1929`, `K2005`, `NIEST`);
  - `regulation` (`RegulationType`) — нарматыўны статус (`add`, `mistake`, `fantasy`, `undesirable`, `limited`, `rare`, `rare_branch`, `obscenism`, `invective`);
  - `Form.type` / `Variant.type` — `nonstandard`, `potential`, `numeral`, `short`;
  - `Form.options` — `anim` / `inanim`; `Paradigm.options` — `usually_plurals`.

---

## 3. Сістэма граматычных тэгаў (`reader/.../tags/`)

Граматычная таксанамія вызначана дэкларатыўна ў файле `reader/src/main/resources/org/alex73/grammardb/tags/belarusian_tags.txt` у выглядзе дрэва з водступамі:

- Кожны вузел задае назву катэгорыі (групы) і набор дазволеных аднасімвальных кодаў з апісаннем (`код=апісанне`).
- Сімвал `*` перад назвай групы вызначае **мяжу парадыгмы** (`latestInParadigm`) — аддзяляе лексіка-граматычную частку (`Paradigm.tag + Variant.tag`) ад формаўтваральнай (`Form.tag`).
- `TagsReader` парсіць тэкставае дрэва ў іерархію `TagNode`, а `BelarusianTags` будуе граф пераходаў `TagLetter` / `OneLetterInfo` і правярае інварыянты:
  - на кожным поўным шляху ад кораня да ліста павінна быць роўна адна пазнака `*`;
  - назвы груп на адным шляху не паўтараюцца;
  - коды на адным узроўні пераходаў унікальныя.
- Спецыяльны сімвал `X` у тэгу азначае часова нявызначаную катэгорыю (павінен адназначна зводзіцца да наступнага вузла пры валідацыі ў `BelarusianTags.getTagLetterAfter`).
- Візуалізацыя дрэва экспартуецца ў `tags.svg` праз `ExportGraphviz`.

---

## 4. Ядро апрацоўкі (`common` і `reader`)

### 4.1. `common`: `StressUtils`

Утрымлівае базавыя аперацыі над націскам: выдаленне знакаў націску (`unstress`), падлік складоў (`syllCount`), пошук і пастаноўку націску з пачатку/канца слова, праверку карэктнасці (`checkStress` — не больш за адзін асноўны націск у частцы слова, толькі пасля галосных) і эўрыстыку для `ё`/`о` або аднаскладовых слоў (`setUsuallyStress`).

### 4.2. `reader`: загрузка, пошук і фільтрацыя

- **`GrammarDB2`** — счытвае ўсе `.xml`, `.xml.gz` і `themes.txt` з каталога паралельна ў пуле з 16 патокаў (`Executors.newFixedThreadPool(16)`), інтэрніруе радкі (`String.intern()`) для змяншэння спажывання памяці і захоўвае спіс `Paradigm` ды дрэва `Theme`.
- **`GrammarFinder`** — пабудаваны для хуткага пошуку кандыдатаў сярод ~260+ тыс. парадыгм без поўнага перабору:
  - стварае масіў-хэш-табліцу памерам `256 * 1024` бакетаў (`Paradigm[][]`), індексуючы ўсе лемы і формы;
  - перад хэшаваннем прыводзіць літары да цвёрдых/уніфікаваных адпаведнікаў (`LETTERS_HASH`: `ґ→г`, `ў→у`, `й→і`, `ё→о`, `е→э`, `я→а`, `ю→у`, `ь→0`), што дазваляе знаходзіць падобныя формы;
  - асобна індэксуе `morph` і `fan` для імгненнага пошуку марфемнага разбору і транскрыпцыі.
- **`FormsReadyFilter`** — адзіная кропка адбору дадзеных для экспарту ў двух рэжымах:
  - **`MODE.SHOW`** (публічны рэліз і паказ карыстальніку): патрабуе наяўнасці хаця б аднаго слоўніка (з улікам `piskunou2012`), правапісу `A2008`, адкідвае `K*`, пакідае толькі стандартныя формы або формы з лічэбнікамі (`FormType.NUMERAL`), улічвае `regulation` (`ADD`, `RARE`, `RARE_BRANCH` уключаюцца; `MISTAKE`, `FANTASY`, `UNDESIRABLE`, `LIMITED`, `OBSCENISM`, `INVECTIVE` адкідваюцца).
  - **`MODE.SPELL`** (праверка правапісу): дадаткова адкідвае `F*` (часткі слоў), шматслоўныя лемы (з прагалам), слоўнік `piskunou2012`, а таксама `RARE` і `RARE_BRANCH`.
- **`WordMorphology`** — спалучае `Paradigm`, `Variant`, `Form` і прымяняе марфалагічныя/фанетычныя змены (`prystauki`, `zmienyFanietyki`).

---

## 5. Валідацыя базы (`checker`)

Модуль `checker` забяспечвае кантроль якасці XML-файлаў:

1. **XSD-валідацыя**: `CheckGrammarDB.validateXMLs()` правярае кожны файл у `data/` па схеме `Paradigm.xsd`.
2. **Лінгвістычныя і структурныя праверкі** (`CheckGrammarDB.check()`):
   - прысваенне ўнікальных `pdgId`;
   - праверка ўнікальнасці парадыгм, варыянтаў і форм;
   - валідацыя тэгаў праз `BelarusianTags` (`isValidParadigmTag`, `isValidFormTag`);
   - праверка лем, націскаў, складоў, спалучальнасці літар, спецыфічныя правілы для дзеясловаў (`checkV*`) і назоўнікаў (`checkN*`, колькасць і супадзенне форм, асабовасць).
   - падтрымка выключэнняў праз атрыбут `Variant.rules` (напрыклад, `exSyllCount`, `exStress`, `exFormsCount`, `exCheckLetters`).
3. **Апрацоўка памылак**: праблемныя парадыгмы выдаляюцца з асноўнага патоку, атрымліваюць тэг `<e>...</e>` з апісаннем і захоўваюцца ў асобныя файлы `_pamylki_<тып>.xml`.
4. **Графічны інтэрфейс (`DbUtilUI`)**: Swing-дадатак (галоўны клас у `GrammarDB-check-jar-with-dependencies.jar`), які робіць рэзервовую копію ў `bak/yyyyMMdd-HHmmss/`, запускае праверку або сартаванне і перазапісвае `data/`.

---

## 6. Канвеер зборкі, кампіляцыі і экспарту (`compiler`, `data-assembly`, `spell-languagetool`)

### 6.1. Зборка рэлізу і слоўнікаў (`mvn package`)

```
data/*.xml
   │
   ├──[compiler:export-database]──► data-assembly/target/
   │                                  ├── export/*.xml              (MODE.SHOW — правераны рэліз)
   │                                  └── to-review-no-show/*.xml   (адфільтраваныя парадыгмы)
   │
   ├──[compiler:export-spell-checker]──► data-assembly/target/export/
   │                                       ├── spellchecker/slovy-2008.txt        (MODE.SPELL, без націскаў)
   │                                       ├── spellchecker/slovy-2008-stress.txt (MODE.SPELL, з націскамі)
   │                                       └── ocr/slovy.txt                      (усе словы з базы)
   │                                       * ExportSpellChecker.duplicateU() дадае варыянты на "ў" для ненаціскнога пачатковага "у"
   │
   ├──[data-assembly:package]────────► RELEASE-YYYYMM.zip + RELEASE-YYYYMM.jar
   │
   └──[spell-languagetool]
        └──[compiler:compile-lt-spell-checker] (slovy-2008.txt + be_BY.info)
              └──► be_BY.dict (Morfologik FSA) ──► JAR для LanguageTool (/org/languagetool/resource/be/hunspell/)
```

### 6.2. Пабочныя фарматы экспарту і ўтыліты выпраўлення (`compiler`)

Акрамя Maven-плагіна, модуль `compiler` утрымлівае асобныя Java-утыліты (запуск праз `exec:java`):
- `ExportUniMorph` — канвертацыя праверанай базы (`MODE.SPELL`) у фармат UniMorph (`unimorph/bel.txt`, `bel_voc.txt`).
- `ExportParquet` — экспарт поўнай базы ў Avro/Snappy Parquet (`/tmp/grammardb.parquet`) для публікацыі датасэту.
- `ExportGraphviz` — генерацыя дыяграмы дрэва тэгаў (`tags.svg`) праз Graphviz `dot`.
- `ExportToTagger` — экспарт `tagger/tag_tree.json` і `tagger/forms.tsv` для ML-модуля.
- `org.alex73.grammardb.utils.fix.*` (`ExportToFixTag`, `ExportToFixStress`, `ExportMnoznyLik`, `FixTags`, `FixVerbTransitivity`) — дапаможныя скрыпты для пошуку прабелаў (`fixtag.tsv`, `nostress.tsv`) і масавых міграцый XML-дадзеных.

---

## 7. Модуль аўтаматычнага размячання тэгаў (`tagger/`)

Модуль `tagger/` рэалізуе **структураваную класіфікацыю з абмежаваннем па дрэве** для прадказання прапушчаных літар (`X`) у поўных тэгах. Архітэктурна ён абапіраецца на дакладную копію дрэва тэгаў (`tag_tree.json`), экспартаваную з Java (`ExportToTagger`):

- **Падрыхтоўка дадзеных (`tagger/common/`)**:
  - `splits.py` — дэтэрмінаванае разбіццё па лемах (80% `train`, 10% `val`, 10% `test`), каб формы адной лемы не траплялі ў розныя выбаркі;
  - `tag_tree.py` — навігацыя па дрэве і вылічэнне дазволеных наступных літар для маскіравання;
  - `masking.py` — генерацыя навучальных прыкладаў з суфіксным маскіраваннем;
  - `text.py`, `vocab.py`, `dataset.py` — ачыстка націскаў і струменевая загрузка `forms.tsv`.
- **Мадэлі**:
  1. **Baseline (`train_baseline.py`, `baseline_model.py`)** — асобны класіфікатар `LightGBM` для кожнай граматычнай катэгорыі па n-грамах канчаткаў слова і лемы і вядомым прэфіксе тэга (`artifacts/baseline.zip`).
  2. **BiLSTM (`train_bilstm.py`, `bilstm_model.py`)** — сімвальны BiLSTM-энкодэр слова і лемы + GRU-дэкодэр па пазіцыях тэга + лінейная галава з дынамічным маскаваным Softmax па дазволеных дзецях бягучага вузла `tag_tree.json` (`artifacts/bilstm.pt`).
- **Ацэнка і інферэнс**: `evaluate_compare.py` параўноўвае абедзве мадэлі на `test`-спліце (`artifacts/comparison.json`), а `set_tags.py` запаўняе `X` у `fixtag.tsv` і захоўвае вынікі ў `fixtag-fixed.tsv` (без аўтаматычнага запісу назад у `data/*.xml`).
