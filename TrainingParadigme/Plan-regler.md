# Plan-regler – regler for plan-motoren

**Denne fil er de præcise regler, som plan-motoren (Feature-003 "Calculate training plan") bygger og genberegner træningsplaner efter.** *Udkast 2026-11-08, ikke godkendt.*

*Implementeret i Running Coach (Feature-003, version 31) 2026-11-08. Åbne beslutninger bruger de foreslåede værdier: `P-02` (2 blokke skarpning fra 12 uger), `P-15` (lofter for long run), `P-50` (80 %). `P-03`, `P-04` og `P-11` (kortere blokke og konservativ progression) er ikke i brug, før beslutningen er taget. Mangler atletens tilgængelige dage eller ugentlige distance, bruges 5k-2026's ugestruktur og 20 km, og planen får en note.*

Træningsparadigmet (Training-Paradigme.md) beskriver, *hvorfor* planen ser ud, som den gør. Denne fil beskriver, *hvad* motoren gør. Definitionsfilerne (Training-*.md) beskriver, *hvordan* det enkelte pas løbes.

## Konventioner
- **Hver regel har et ID** (`R-01`, `R-02` …). ID'er genbruges aldrig. Koden og testene henviser til dem, ligesom de henviser til element-ID'erne i Event Modellen.
- **Ingen konkrete atlet-tal.** Alt er relativt til LT-pace, LT-puls og atletens ugentlige distance. Konkrete tal står i atletens løbeprofil (Feature-002) og i Athlete-zones.md.
- **Parametre** står i tabeller med et ID (`P-01` …), så de kan ændres uden at ændre reglerne.
- **Paradigme-tjek** har et ID (`K-01` …) og henviser til det afsnit i Training-Paradigme.md, de bygger på (afsnit 12).
- Værdier mærket *(5k-2026)* er udledt af det nuværende 5 km-program og er startværdier, indtil de er godkendt.
- **Beslut** markerer et spørgsmål, der skal afgøres, før reglen er endelig.
- Ændres en regel, rettes denne fil først og derefter koden.

## Begreber

| Begreb | Betydning |
|---|---|
| Plan start | Mandagen, planen starter (Feature-006) |
| Målugen | Ugen med målløbet. For "Run longer" ugen med målets dato |
| Blok | En række uger, der slutter med en deload-uge eller race-ugen |
| Fase | **Generel** eller **skarpning** (Training-Paradigme.md, Faser). "Run longer" har kun generel fase |
| Ugens rolle | **Indkøring**, **belastning 1–3**, **deload** eller **race-uge** |
| Kvalitetspas | Pas af typen Speed, Threshold, Tempo, Race og Speed (test) |
| Ugevolumen | Summen af ugens distancer uden morgenløb, rundet til hele km |
| Startvolumen | Atletens ugentlige distance fra løbeprofilen (Feature-002) |

## Input

| Input | Kilde |
|---|---|
| Primært mål: distance og dato | Feature-006 |
| Testløb: distance og dato | Feature-006 |
| Plan start | Feature-006 |
| Zoner: LT-pace, LT-puls, LT1 og maxpuls | Feature-002 |
| Ugentlig distance | Feature-002 |
| Tilgængelige dage og deres fokus | Feature-002 |
| Atletens alder | Feature-001 (fødselsdato) |
| Skadestatus | Feature-009 (foreslået, findes ikke endnu) |

## 1. Horisont

- **R-01** Planen går fra Plan start til og med målugen.
- **R-02** En plan er mindst 4 uger.

## 2. Blokke og faser

- **R-10** Planen deles i blokke, der tælles baglæns fra målugen.
- **R-11** En blok er `P-01` belastningsuger efterfulgt af én deload-uge.
- **R-12** Den sidste blok slutter med race-ugen i stedet for en deload-uge.
- **R-13** Er antallet af uger ikke et helt antal blokke, lægges de overskydende uger forrest som **indkøring** uden deload. Indkøringsuger holder startvolumen og tæller ikke som belastningsuger i K-05.
- **R-14** Den sidste blok (`P-02` blokke) er **skarpning**. Blokkene før er **generel fase**.
- **R-15** Belastningsugerne i en blok har rollerne belastning 1, 2 og 3 i rækkefølge.
- **R-16** "Run longer" har ingen skarpning og ingen race-uge. Alle blokke slutter med en deload-uge.
- **R-17** Er atleten `P-03` år eller ældre, eller er skadestatus *Returning*, er blokkene `P-04` belastningsuger + én deload-uge. *Ikke i brug, før åben beslutning 2 er taget; motoren bruger altid `P-01`.*

| ID | Parameter | Værdi |
|---|---|---|
| P-01 | Belastningsuger pr. blok | 3 *(5k-2026)* |
| P-02 | Antal blokke i skarpning | 1 *(5k-2026)*. **Beslut:** Paradigmet siger 6–8 uger, dvs. 2 blokke |
| P-03 | Alder for kortere blokke | 45. **Beslut** |
| P-04 | Belastningsuger pr. blok ved kortere blokke | 2 |

## 3. Ugevolumen

- **R-20** Første uge har startvolumen.
- **R-21** En uge er højst `P-10` større end den største af de 4 foregående uger, som tæller i K-03 (+1 km for afrunding). Er målet fra R-20 til R-25 større, bruges grænsen. *`P-11` for atleter omfattet af R-17 er ikke i brug endnu.*
- **R-22** En deload-uge er `P-12` mindre end belastningsugen før.
- **R-23** Ugen efter en deload-uge har samme volumen som den sidste belastningsuge før deload.
- **R-24** Ugevolumen er aldrig over startvolumen × `P-13` og aldrig over distancens loft (`P-15`).
- **R-25** Race-ugen er `P-14` af den største uge i planen. Målløbet tæller med.
- **R-26** Volumen tæller ikke morgenløb.

| ID | Parameter | Værdi |
|---|---|---|
| P-10 | Største stigning pr. uge | 10 % *(5k-2026: 8–11 %)* |
| P-11 | Største stigning pr. uge, konservativ | 7 % |
| P-12 | Reduktion i deload-uge | 20 % *(5k-2026: 14–24 %)* |
| P-13 | Loft i forhold til startvolumen | × 1,4 *(5k-2026: × 1,39)* |
| P-14 | Race-ugens volumen | 75 % *(5k-2026: 74 %)* |

| ID | Distance | Loft for ugevolumen | Loft for long run |
|---|---|---|---|
| P-15a | Mile og 5 km | **Beslut** | 14 km. **Beslut** |
| P-15b | 10 km | **Beslut** | 16 km. **Beslut** |
| P-15c | Halvmaraton | **Beslut** | 20 km. **Beslut** |
| P-15d | Run longer | **Beslut** | **Beslut** |

## 4. Ugens dage

- **R-30** Hver ugedag har det fokus, atleten har valgt i løbeprofilen: Speed, Threshold/Tempo, Long run, Easy, Recovery eller ingen træning. **Motoren vælger ikke dage.**
- **R-31** Højst to kvalitetspas pr. uge, aldrig på hinanden følgende dage (håndhæves allerede, når atleten vælger dage, Feature-002).
- **R-32** Et testløb eller målløb tager pladsen for kvalitetspasset på sin dag. Har dagen ikke et kvalitetspas, fjernes ugens første kvalitetspas.
- **R-33** Dagen før et testløb eller målløb er rolig: kun et roligt løb eller morgenløb, ellers hvile.

## 5. Ugevolumen fordelt på dagene

Fordelingen sker i denne rækkefølge:

- **R-40** **Kvalitetspas** får den distance, deres variant giver, inklusive indpakning (afsnit 7).
- **R-41** **Long run** er `P-20` af ugevolumen. Den stiger højst 1 km pr. belastningsuge (Training-LongRun.md), er højst distancens loft (`P-15`), er under 2 timer (K-07) og bruger varianten *Kort* i deload- og indkøringsuger.
- **R-42** **Easy-dagene** deler resten ligeligt, hver mindst `P-21` og højst lige så lang som ugens long run. Strides og pauserne mellem dem tæller med i ugevolumen. Kan resten ikke placeres, bliver ugen mindre end målet, og planen får en note.
- **R-43** **Recovery-dage** er hvile eller et valgfrit morgenløb (Training-Recovery.md) og tæller ikke med.
- **R-44** Er resten for lille til R-42, fjernes easy-dage (søndag først, derefter de seneste). Long run skæres først, når der ingen easy-dage er tilbage. Kvalitetspas beskyttes (Training-Paradigme.md, Restitution og tilpasning: søndagsvolumen skæres før long run).

| ID | Parameter | Værdi |
|---|---|---|
| P-20 | Long runs andel af ugevolumen | 25–30 % *(5k-2026: 23–28 %)* |
| P-21 | Mindste distance for et easy-pas | 3 km *(5k-2026)* |

## 6. Valg af pas

- **R-50** Et pas har samme type som dagens fokus, og det vælges kun blandt definitionsfilerne (Training-*.md).
- **R-51** Har en type flere definitioner, roteres de efter ugens rolle (tabellen nedenfor).
- **R-52** Varianten vælges ud fra ugens rolle og blokkens nummer med kolonnen *Ugens rolle* i definitionsfilens tabel over varianter.
- **R-53** Er threshold-arbejdet (km i threshold og korte threshold-stykker) over `P-30` af ugevolumen, løbes de lange stykker som sub-threshold, og er det stadig for meget, vælges en kortere variant (Training-Pyramid.md, Dosering: "løb 5′ og 8′ som sub-threshold, eller vælg en kortere variant"). Doseringen kontrolleres igen mod ugens faktiske volumen. I race-ugen bliver 3 × 3′ til Tempo 10 min, hvis den er for meget. De første uger i en blok (indkøring og belastning 1) og deload-uger er altid sub-threshold (Athlete-zones.md).
- **R-54** I skarpningen bruges racespecifikke pas for måldistancen. **Der findes endnu ingen definitioner af racespecifikke pas.** Indtil de er skrevet, bruges pasene fra den generelle fase, og rotationen fortsætter.

| ID | Parameter | Værdi |
|---|---|---|
| P-30 | Højeste andel threshold-arbejde pr. pas | 10 % (Training-Pyramid.md) |

### Rotation

Tabellen siger, *hvilken* definition hver dag bruger. *Hvilken variant* står i kolonnen *Ugens rolle* i definitionsfilens tabel over varianter (R-52).

| Fokus | Indkøring | Belastning 1 | Belastning 2 | Belastning 3 | Deload | Race-uge |
|---|---|---|---|---|---|---|
| **Speed** | 10-20-30 | 10-20-30 | 10-20-30 | 10-20-30 | 10-20-30 | 10-20-30 |
| **Threshold/Tempo** | Pyramide | Pyramide | Tempo | 20 × 400 | Pyramide | Pyramide |
| **Long run** | Long run | Long run | Long run | Long run | Long run | – (målløbet) |
| **Easy** | Easy run | Easy run | Easy run | Easy run | Easy run | Easy run |
| **Recovery** | Recovery | Recovery | Recovery | Recovery | Recovery | Recovery |

- **R-55** Første uge efter en pause bruger indkøringens varianter, uanset ugens rolle.
- **R-56** Finder motoren ingen variant med ugens rolle, bruges den korteste variant med en rolle, og planen får en note.

Udledt af 5k-2026, som har tre blokke. Varianterne for blok 4 og senere er et skøn: 5k-2026 bruger aldrig pyramide 2-5-8-5-2 eller 20 × 400 med 15 eller 20 stk. I blok 3 har 5k-2026 rækkefølgen tempo, pyramide, 20 × 400 og kun 3 blokke 10-20-30 i belastning 3.

## 7. Indpakning: opvarmning og nedløb

- **R-60** Et kvalitetspas pakkes ind efter tabellen. En definitionsfil kan angive sin egen indpakning, som så har forrang.
- **R-61** Opvarmningen er i easy/long-zonen, nedløbet i restitutionszonen (Athlete-zones.md).

| Type | Opvarmning | Strides | Nedløb |
|---|---|---|---|
| Speed | 15 min | – | 10 min |
| Threshold og Tempo | 15 min | – | 10 min |
| Speed (test) og Race | 15 min | 4 × 20″ | 15 min |
| Long run, Easy og Recovery | Ingen. Strides står i definitionen | – | Ingen |

Alle tider er *(5k-2026)*.

## 8. Testløb, målløb og restitution

- **R-70** Testløb og målløb bygges efter Training-Race.md, Training-MileTest.md eller Training-5KTest.md.
- **R-71** Efter et testløb og efter målløbet følger restitutionen Training-Recovery.md (Dosering): recovery-dage først, derefter intet kvalitetspas før den dag, tabellen angiver. Et kvalitetspas før den dag bliver til ugens første rolige løb.
- **R-72** Målløbet er planens sidste pas. Dagene efter er hvile, og planen slutter med race-ugen.

## 9. Skadestatus

*Afventer Feature-009 "Manage injury status".*

- **R-80** *Healthy*: fuld plan.
- **R-81** *Niggle*: Speed-pas bliver til rolige løb. Threshold og tempo bruger den korteste variant. Long run og ugevolumen stiger ikke.
- **R-82** *Returning*: Første uge er kun rolige løb og recovery. Volumen starter ved `P-40` af ugen før skaden og følger derefter R-21 (konservativ). Threshold og tempo vender tilbage før speed. Blokkene følger R-17.
- **R-83** *Injured*: Alle pas er hvile, indtil status ændres.

| ID | Parameter | Værdi |
|---|---|---|
| P-40 | Startvolumen ved genoptræning | 60 %. **Beslut** |

## 10. Genberegning

- **R-90** En genberegning starter næste mandag. Den aktuelle uge ændres ikke.
- **R-91** Undtagelse: En ændring af skadestatus genberegner fra i dag.
- **R-92** Gennemførte pas og pas før genberegningen ændres aldrig.
- **R-93** Ved nye zoner beholder hvert trin sin placering i zonen. Pulstal, der er zonegrænser, følger de nye grænser. Andre pulstal beholder deres procent af LT-puls.

## 11. Byg, kontrollér, ret

Motoren bygger planen med reglerne i afsnit 1–10, kontrollerer den mod paradigmet (afsnit 12) og retter de uger, der fejler. **Kvalitetssikringen holdes altid op mod Training-Paradigme.md.** Er paradigmet og 5k-2026 uenige, vinder paradigmet.

- **R-95** Efter beregningen kontrolleres planen mod alle paradigme-tjek i afsnit 12.
- **R-96** Fejler et krav, rettes ugen i denne rækkefølge, indtil kravet er opfyldt. Efter hver rettelse kontrolleres igen:
  1. Morgenløb fjernes
  2. Søndagsvolumen skæres
  3. Long run skæres
  4. Easy-dagene skæres, dog ikke under `P-21`
  5. Et kvalitetspas får en kortere variant
  6. Et kvalitetspas bliver til et roligt løb

  Rækkefølgen følger paradigmet: intensitet er den største risiko, og kvalitetspas beskyttes (Restitution og tilpasning).

  I motoren: K-01 (mere end 2 kvalitetspas eller kvalitetspas på dage i træk) og K-08 (kvalitetspas eller long run dagen efter long run) rettes med trin 6 eller ved at gøre den sidste long run til et roligt løb. K-02 rettes med R-53. K-03 rettes ved at fjerne easy-dage (søndag først) og til sidst gøre det seneste kvalitetspas til et roligt løb. K-07 rettes ved at skære long run. Løb flyttes aldrig.
- **R-97** Kan et krav stadig ikke opfyldes, gemmes planen med en advarsel i kvalitetsrapporten (afsnit 13). En plan gemmes aldrig uden rapport.
- **R-98** Har motoren flere lovlige muligheder (rotation, variant eller fordeling af volumen), vælges den, der opfylder flest mål. Er der lighed, vælges den, der ændrer mindst i forhold til den gamle plan (K-27).
- **R-99** Samme input giver altid samme plan.

## 12. Paradigme-tjek

Hvert tjek har et ID (`K-01` …) og henviser til afsnittet i Training-Paradigme.md, det bygger på. ID'er genbruges aldrig.

- **Krav** er paradigmets sikkerhedsregler. De må aldrig brydes (R-96, R-97).
- **Mål** er paradigmets kvalitetsprincipper. De giver point, når motoren vælger mellem lovlige muligheder (R-98).

### Krav

| ID | Tjek | Paradigmet |
|---|---|---|
| K-01 | Højst 2 kvalitetspas pr. uge ud over strides, aldrig på hinanden følgende dage | Intensitetsfordeling og dosering; kerneprincip 5 |
| K-02 | Threshold- og tempoarbejdet i et pas er højst `P-30` af ugevolumen | Intensitetsfordeling og dosering |
| K-03 | Ugevolumen er højst `P-10` over den største af de 4 foregående uger (+1 km for afrunding). Deload-uger, race-ugen og uger med et testløb tæller hverken som reference eller tjekkes: et testløbs distance er atletens valg, ikke progression | Kerneprincip 5; Restitution og tilpasning |
| K-04 | I en uge, hvor et kvalitetspas får en længere variant, stiger ugevolumen ikke. **Beslut:** krav eller mål? Indtil da vurderes det som et mål | Kerneprincip 5 |
| K-05 | Der er en deload-uge senest hver 4. uge (hver 3. ved konservativ profil) | Restitution og tilpasning |
| K-06 | Efter et testløb og målløbet følger restitutionen Training-Recovery.md | Faser: Skarpning og taper; Training-Recovery.md |
| K-07 | Long run har puls under LT1-loftet, og den forventede tid er under 2 timer | Long run |
| K-08 | Dagen efter long run er hverken et kvalitetspas eller en long run | Long run |
| K-09 | Hvert pas har en definitionsfil, en type, der passer til dagens fokus, og et formål | Energisystemer og pastyper; kerneprincip 4 |
| K-10 | Hvert trin har pace og puls fra atletens aktuelle zoner, aldrig fra målpace | Kerneprincip 3 |
| K-11 | Planen slutter med en race-uge og målløbet som sidste pas, medmindre målet er "Run longer" | Faser: Skarpning og taper |
| K-12 | Gennemførte pas og pas før genberegningens start er uændrede (R-92) | – (planens integritet) |

### Mål

| ID | Tjek | Måles som | Paradigmet |
|---|---|---|---|
| K-20 | **Diamant:** Alle systemer trænes hver uge i den generelle fase | Ugen har threshold eller tempo, speed, long run og strides | Kerneprincip 2; Faser: Generel fase |
| K-21 | Racepace introduceres tidligt i lav dosis | Mindst ét pas med indhold i racepace pr. blok i den generelle fase | Faser: Generel fase |
| K-22 | **Fra generelt til specifikt:** Hvert racespecifikt pas ligner løbet mere end det forrige | I skarpningen har hvert pas af samme definition længere stykker, kortere pauser eller mere distance i racepace end det forrige, og aldrig en hurtigere pace end racepace | Kerneprincip 1; Faser: Racespecifik fase |
| K-23 | Hovedparten af ugens km er roligt under LT1 | Andelen af ugens km under LT1 er mindst `P-50` | Intensitetsfordeling og dosering |
| K-24 | **Taper:** Volumen ned, intensitet bevaret | Race-ugen har lavere volumen end ugen før og mindst ét kvalitetspas i en kort variant | Faser: Skarpning og taper |
| K-25 | Hurtighed vedligeholdes | Strides mindst `P-51` gange pr. uge | Faser: Racespecifik fase |
| K-26 | Testløb fungerer også som racespecifik træning | Et testløb i de sidste 8 uger før målløbet er ikke længere end målløbet | Faser: Skarpning og taper |
| K-27 | **Konsistens:** En genberegning ændrer så lidt som muligt | Antal pas fra genberegningens start, der er ændret i forhold til den gamle plan | – (står ikke i paradigmet; planens stabilitet) |

| ID | Parameter | Værdi |
|---|---|---|
| P-50 | Mindste andel af ugens km under LT1 | **Beslut** (f.eks. 80 %) |
| P-51 | Mindste antal pas med strides pr. uge | 2 *(5k-2026: long run og easy-pas)* |

### Ikke målt endnu

Disse dele af paradigmet kan motoren ikke kontrollere i dag. De står i kvalitetsrapporten som *ikke målt*, så det er synligt.

| Paradigmet | Hvorfor |
|---|---|
| Vægten forskydes mod atletens svagheder (Faser: Generel fase) | Svagheder er ikke et input. **Beslut** |
| Styrke 2 × 20 min/uge (Energisystemer og pastyper) | Styrketræning er uden for løsningen (Feature-003). **Beslut:** skal paradigmet eller løsningen ændres? |
| Fordelingen af km på intensiteter vurderes (Intensitetsfordeling og dosering) | Rapporteres pr. uge (afsnit 13), men har kun en grænse for andelen under LT1 (K-23) |
| Tegn på træthed og overbelastning (Restitution og tilpasning) | Kræver data fra gennemførte pas (afsnit 14) |

## 13. Kvalitetsrapport

- **R-110** Hver plan får en kvalitetsrapport, der gemmes med planen og vises i appen.
- **R-111** For hvert tjek viser rapporten *opfyldt*, *ikke opfyldt* eller *ikke målt*, hvilke uger det gælder, og hvorfor.
- **R-112** Rapporten viser hver rettelse, motoren har lavet (R-96): uge, hvad der blev ændret, og hvilket tjek der udløste den.
- **R-113** Rapporten viser fordelingen af km på zoner for hver uge.
- **R-114** Rapporten viser motorens noter, f.eks. når der ikke fandtes en variant (R-56), eller når et krav ikke kunne opfyldes (R-97).

**Kræver en ændring i modellen:** AGG-03 Training plan i Feature-003 skal have feltet `Quality report`.

## 14. Test og opfølgning

Kvalitetssikringen er også en del af udviklingen af motoren:

1. **Hvert tjek er en test.** Hvert `K-ID` har tests, og testene henviser til ID'et.
2. **Tilfældige input.** En test genererer mange kombinationer af antal uger (4–30), startvolumen, dage, testløb og skadestatus og kræver, at **alle krav** (K-01 til K-12) er opfyldt i hver plan.
3. **Referenceplaner.** 5k-2026 og et antal planer, atleten har godkendt: 10 km på 16 uger, halvmaraton, "Run longer", en plan på 4 uger og genoptræning efter skade. Motorens plan sammenlignes med dem med tolerancer, og en afvigelse vises som en forskel, der godkendes eller afvises. Bryder en referenceplan selv paradigmet, rettes referenceplanen.
4. **Review under udvikling.** Claude læser paradigmet og genererede planer og peger på brud, som tjekkene ikke fanger. Et fund bliver enten et nyt tjek eller en rettelse i paradigmet. Det sker kun under udviklingen, ikke i appen.
5. **Data fra gennemførte pas.** Missede pas, puls over zonen og stigende puls ved samme pace (Feature-004 og Garmin) viser, om planerne er for hårde. Det bruges til at justere parametrene.

## Åbne beslutninger

1. **P-02:** Skarpning på 1 blok (5k-2026) eller 2 blokke (paradigmet: 6–8 uger)? Forslag: følg paradigmet, dvs. 2 blokke, når planen er mindst 12 uger.
2. **P-03:** Ved hvilken alder bruges kortere blokke? Forslag: gør den konservative profil til et valg i løbeprofilen i stedet for at udlede den af alderen.
3. **P-13 og P-15:** Loft for ugevolumen og long run. Forslag: et felt "Maks. ugevolumen" i løbeprofilen i stedet for faste lofter pr. distance.
4. **P-40:** Startvolumen ved genoptræning.
5. **P-50:** Mindste andel af ugens km under LT1.
6. **K-04:** Er "volumen og intensitet stiger ikke i samme uge" et krav eller et mål?
7. **R-54:** Racespecifikke pas til 5 km og 10 km skal defineres, før skarpningen kan være racespecifik. Indtil da er K-22 *ikke opfyldt*.
8. **Svagheder og styrke:** Skal de være input til motoren, eller skal paradigmet ændres? (Afsnit 12, Ikke målt endnu.)
