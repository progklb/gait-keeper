package com.erl.gaitkeeper

import com.erl.gaitkeeper.data.Demo
import com.erl.gaitkeeper.data.Extra
import com.erl.gaitkeeper.data.Json
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.Visit
import com.erl.gaitkeeper.data.carryForward
import com.erl.gaitkeeper.data.mergePatients
import com.erl.gaitkeeper.logic.Pronouns
import com.erl.gaitkeeper.logic.Reports
import com.erl.gaitkeeper.logic.Trends
import com.erl.gaitkeeper.logic.VisitContext
import com.erl.gaitkeeper.logic.gaitFindings
import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.logic.pattern
import com.erl.gaitkeeper.Trend
import com.erl.gaitkeeper.badness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val horse = Patient(id = "p1", name = "Star", breed = "Warmblood", sex = "mare", upd = 1)

    // A backup exactly as the HTML prototype writes it.
    private val prototypeBackup = """
        {"app":"equine-physio","v":1,"patients":[{"id":"p1700000000000","kind":"patient","name":"Bella","owner":"Sam","age":"11","breed":"TB mare","disc":"Dressage",
         "visits":[{"d":"7 Dec","iso":"2025-12-07T08:00:00.000Z","s":{"trotS":2,"lungeL":1,"p_thoracic_L":2,"cervL":2},
           "t":{"trotS|LF":true,"trotS|head nod":true,"cf_neck|ewe neck":true,"p_thoracic_L|spasm":false},
           "x":{"trotS":[{"l":"RF","s":2,"f":{"dishing":true}}]},"m":["Laser","PEMF"],"n":"laser 6J","cn":"long toe","pc":{"lungeL":"trot","lungeR":""}}],
         "upd":1700000000000}]}
    """.trimIndent()

    @Test fun prototypeBackupImportsAndRoundTrips() {
        val ps = Json.parseBackup(prototypeBackup)
        assertEquals(1, ps.size)
        val v = ps[0].visits.single()
        assertEquals(2, v.s["trotS"])
        assertTrue(v.on("trotS|LF"))
        assertFalse(v.on("p_thoracic_L|spasm"))
        assertEquals(Extra("RF", 2, mapOf("dishing" to true)), v.x["trotS"]!!.single())
        assertEquals("trot", v.pc["lungeL"])
        assertEquals(listOf("Laser", "PEMF"), v.m)
        // our export reads back to the same thing
        val again = Json.parseBackup(Json.backup(ps))
        assertEquals(ps, again)
        assertTrue(Json.backup(ps).contains("\"app\": \"equine-physio\""))
    }

    @Test fun demoNeverExported() {
        assertTrue(Json.parseBackup(Json.backup(listOf(Demo.patient, horse))).none { it.demo || it.id == "demo" })
    }

    @Test fun importMergesByIdNewerWins() {
        val old = horse.copy(name = "Old", upd = 5)
        val (m1, n1) = mergePatients(listOf(old), listOf(horse.copy(name = "Newer", upd = 9), horse.copy(id = "p2", upd = 1)))
        assertEquals(2, n1)
        assertEquals("Newer", m1.first { it.id == "p1" }.name)
        val (m2, n2) = mergePatients(m1, listOf(horse.copy(name = "Stale", upd = 2)))
        assertEquals(0, n2)
        assertEquals("Newer", m2.first { it.id == "p1" }.name)
    }

    @Test fun carryForwardCopiesAllButTreatments() {
        val last = Visit(d = "1 Dec", iso = "x", s = mapOf("trotS" to 3), t = mapOf("trotS|LF" to true),
            x = mapOf("trotS" to listOf(Extra("RH", 2))), m = listOf("Laser"), n = "notes", cn = "conf", pc = mapOf("lungeL" to "walk"))
        val v = carryForward(last, "8 Dec")
        assertEquals(3, v.s["trotS"]); assertTrue(v.on("trotS|LF")); assertEquals("walk", v.pc["lungeL"])
        assertTrue(v.m.isEmpty()); assertEquals("", v.n); assertEquals("conf", v.cn); assertEquals(last.x, v.x)
        assertNull(v.iso); assertEquals("8 Dec", v.d)
    }

    private fun cur(score: Int, limb: String, extra: List<Extra>) =
        Visit(d = "8 Dec", s = mapOf("trotS" to score), t = mapOf("trotS|$limb" to true), x = mapOf("trotS" to extra))

    @Test fun limbPatterns() {
        assertEquals("bilateral", pattern(cur(2, "LF", listOf(Extra("RF", 2))), "trotS")!!.cls)
        assertEquals("bilateral", pattern(cur(2, "LH", listOf(Extra("RH", 1))), "trotS")!!.cls)
        assertEquals("concomitant", pattern(cur(2, "LF", listOf(Extra("RH", 1))), "trotS")!!.cls)
        assertEquals("multilimb", pattern(cur(2, "LF", listOf(Extra("RH", 1), Extra("LH", 1))), "trotS")!!.cls)
        assertNull(pattern(cur(2, "LF", emptyList()), "trotS"))
    }

    @Test fun clinicalUsesTermsOwnerUsesPlaces() {
        val v = cur(2, "LH", listOf(Extra("RH", 2)))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        assertTrue(Reports.clinical(ctx).contains("(bilateral stiffness)"))
        val owner = Reports.ownerSummary(ctx)
        assertTrue(owner, owner.contains("stiffness in the left hind and right hind legs"))
        assertFalse(owner.contains("bilateral"))
    }

    @Test fun ownerGaitTermsFollowGrade() {
        fun owner(g: Int) = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), Visit(d = "x", s = mapOf("trotS" to g), t = mapOf("trotS|LF" to true))))
        assertTrue(owner(1).contains("Trot in a straight line: mild asymmetry in the left front leg."))
        assertTrue(owner(2).contains("Trot in a straight line: stiffness in the left front leg."))
        assertTrue(owner(4).contains("Trot in a straight line: lameness in the left front leg."))
        assertTrue(owner(3).contains("Trot in a straight line: lameness in the left front leg."))
        assertTrue(owner(5).contains("Trot in a straight line: overt lameness in the left front leg."))
    }

    @Test fun soundOnlyMentionedWhenImproved() {
        val v = Visit(d = "x", s = mapOf("walk" to 0, "trotS" to 0))
        val firstVisit = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertFalse(firstVisit, firstVisit.lowercase().contains("sound"))
        val prev = Visit(d = "1 Dec", s = mapOf("walk" to 0, "trotS" to 2))
        val again = Reports.ownerSummary(VisitContext(horse, listOf(prev), prev, v))
        assertTrue(again, again.contains("• Now sound: trot in a straight line (improved since last time)."))
        assertFalse(again.contains("walk"))
    }

    @Test fun clinicalBilateralWording() {
        val v = Visit(d = "x", s = mapOf(
            "p_thoracic_L" to 2, "p_thoracic_R" to 1, "p_gluteal_L" to 1, "p_lumbar_L" to 2, "p_lumbar_R" to 2,
            "hockL" to 2, "hockR" to 2, "fetFL" to 1, "fetFR" to 3, "stifleL" to 1,
        ))
        val r = Reports.clinical(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(r, r.contains("Bilateral caudal trapezius reactivity L>R (2/3, 1/3)"))
        assertTrue(r, r.contains("Bilateral lumbar epaxials reactivity (2/3)"))
        assertTrue(r, r.contains("Left gluteals reactivity 1/3"))
        assertTrue(r, r.contains("Hock reduced range bilaterally (2/3)"))
        assertTrue(r, r.contains("Fetlock – fore reduced range bilaterally R>L (3/3, 1/3)"))
        assertTrue(r, r.contains("Left stifle reduced range 1/3"))
        assertTrue(r, r.contains("GRADING SCALES"))
    }

    @Test fun ownerJointWording() {
        val v = Visit(d = "x", s = mapOf("hockL" to 1, "hockR" to 3, "stifleL" to 2, "stifleR" to 2, "carpusR" to 3))
        val owner = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(owner, owner.contains("• Hock: stiffness on the left; reduced flexion on the right."))
        assertTrue(owner, owner.contains("• Stifle: stiffness on both sides."))
        assertTrue(owner, owner.contains("• Right knee: reduced flexion."))
    }

    @Test fun ownerPalpationUsesPlainAreas() {
        val v = Visit(d = "x", s = mapOf(
            "p_newreg_L" to 1, "p_shoulder_L" to 2, "p_thor3_R" to 1, "p_lumbar_R" to 3, "p_lumbar_L" to 1,
            "p_thoracic_L" to 2, "p_thoracic_R" to 2, "p_h_pecA_L" to 1, "p_h_add_R" to 2, "hockL" to 1,
        ))
        val owner = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(owner, owner.contains("Palpation assessment:\n• Shoulder: tender on the left."))
        assertTrue(owner, owner.contains("• Back: tender on both sides of the withers; tender toward the right mid back; tender on both sides of the lower back, more tenderness to the right."))
        assertFalse(owner, owner.contains("• Withers"))
        assertTrue(owner, owner.contains("• Girth area: tender on the left."))
        assertTrue(owner, owner.contains("• Inner thigh muscles: tender on the right."))
        assertTrue(owner, owner.contains("• Left hock: stiffness."))
        assertFalse(owner.contains("Triceps")); assertFalse(owner.contains("epaxial"))
    }

    @Test fun firstVisitHasNoComparisons() {
        val v = Visit(d = "8 Dec", s = mapOf("trotS" to 2, "p_thoracic_L" to 2))
        val first = Reports.clinical(VisitContext(horse, emptyList(), Visit(), v))
        assertFalse(first.contains("last visit")); assertFalse(first.contains("improved from"))
        val prev = Visit(d = "1 Dec", s = mapOf("trotS" to 3, "p_thoracic_L" to 3))
        val second = Reports.clinical(VisitContext(horse, listOf(prev), prev, v))
        assertTrue(second.contains("improved from 3/5"))
        assertTrue(Reports.ownerSummary(VisitContext(horse, listOf(prev), prev, v)).contains("looking better"))
    }

    @Test fun conformationNeverInOwnerSummary() {
        val v = Visit(d = "8 Dec", t = mapOf("cf_neck|ewe neck" to true, "cf_hockL|sickle hock" to true), cn = "Toes long", m = listOf("Laser"), n = "Laser 6J/cm2")
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val clinical = Reports.clinical(ctx)
        assertTrue(clinical.contains("CONFORMATION")); assertTrue(clinical.contains("Left hock: sickle hock"))
        val owner = Reports.ownerSummary(ctx)
        assertFalse(owner.contains("ewe")); assertFalse(owner.contains("sickle")); assertFalse(owner.contains("Toes long"))
        assertFalse(owner.contains("6J"))
        assertTrue(owner.contains("For treatment today I used laser therapy."))
    }

    @Test fun pronounsFollowSex() {
        val v = Visit(d = "x", s = mapOf("trotS" to 0, "hockL" to 1))
        fun summary(p: Patient) = Reports.ownerSummary(VisitContext(p, emptyList(), Visit(), v))
        assertTrue(summary(horse).contains("stiffness mainly in her left hock"))
        assertTrue(summary(horse.copy(sex = "gelding")).contains("stiffness mainly in his left hock"))
        assertTrue(summary(horse.copy(sex = "")).contains("stiffness mainly in their left hock"))
        assertEquals(Pronouns.SHE, Pronouns.of(horse.copy(sex = "", breed = "TB mare")))
    }

    @Test fun dishingOnlyForForelimbs() {
        val hind = Visit(t = mapOf("trotS|LH" to true))
        assertFalse("dishing" in gaitFindings(hind, "trotS")); assertTrue("hock wobble" in gaitFindings(hind, "trotS"))
        assertTrue(gaitFindings(Visit(), "rein").none { it == "dishing" || it == "hock wobble" })
    }

    @Test fun trendsSplitCirclesByPace() {
        val all = Demo.visits
        val lameness = Trends.charts(all, "Laser")[0]
        val rWalk = lameness.series.first { it.name == "Circle R (walk)" }.values
        assertEquals(listOf(null, null, 2f, null), rWalk)
        assertEquals(listOf(true, true, false, false), lameness.marks)
    }

    @Test fun planAndRecheckInReportsAndBackup() {
        val v = Visit(d = "x", pl = listOf("Carrot stretches daily", "Raised pole work"), rc = "2027-01-12")
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val clin = Reports.clinical(ctx)
        assertTrue(clin, clin.contains("- Carrot stretches daily\n- Raised pole work\n- Re-check: Tue 12 Jan"))
        assertFalse(clin.contains("[Add home exercises"))
        val own = Reports.ownerSummary(ctx)
        assertTrue(own, own.contains("Advice going forward:\n• Carrot stretches daily\n• Raised pole work\nI’d like to see ${horse.name} again around Tue 12 Jan."))
        val back = Json.visitFromJson(Json.visitToJson(v))
        assertEquals(v.pl, back.pl); assertEquals(v.rc, back.rc)
        val next = carryForward(v, "y")!!
        assertEquals(v.pl, next.pl); assertTrue(next.rc.isEmpty())
        assertFalse(Json.visitToJson(Visit()).has("pl"))
    }

    @Test fun mendStreakDueSoonAndSearch() {
        val vs = listOf(Visit(s = mapOf("trotS" to 3)), Visit(s = mapOf("trotS" to 2)), Visit(s = mapOf("trotS" to 1, "cervL" to 3)))
        assertEquals(2, com.erl.gaitkeeper.logic.Progress.mendStreak(vs))
        assertEquals(0, com.erl.gaitkeeper.logic.Progress.mendStreak(vs.reversed()))
        val today = java.time.LocalDate.of(2026, 12, 8)
        val a = horse.copy(id = "a", visits = listOf(Visit(rc = "2026-12-05")))
        val b = horse.copy(id = "b", visits = listOf(Visit(rc = "2026-12-30")))
        val c = horse.copy(id = "c", visits = listOf(Visit(rc = "2026-12-10")))
        val due = com.erl.gaitkeeper.logic.Progress.dueSoon(listOf(a, b, c), today)
        assertEquals(listOf("a" to -3L, "c" to 2L), due.map { it.first.id to it.second })
        assertTrue(com.erl.gaitkeeper.logic.Progress.matches(horse, horse.name.uppercase()))
        assertFalse(com.erl.gaitkeeper.logic.Progress.matches(horse, "zzzz"))
    }

    @Test fun planDoseInReportsAndBackup() {
        val v = Visit(d = "x", pl = listOf("Hand walk", "Check saddle fit"), pt = mapOf("Hand walk" to "10 min"), po = mapOf("Hand walk" to "twice daily"))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        assertTrue(Reports.clinical(ctx).contains("- Hand walk: 10 min, twice daily\n- Check saddle fit"))
        assertTrue(Reports.ownerSummary(ctx).contains("• Hand walk: 10 min, twice daily\n• Check saddle fit"))
        val back = Json.visitFromJson(Json.visitToJson(v))
        assertEquals(v.pt, back.pt); assertEquals(v.po, back.po)
    }

    @Test fun planRepsAndSets() {
        val v = Visit(pl = listOf("Carrot stretches", "Poles"), pr = mapOf("Carrot stretches" to "5", "Poles" to "each side"), ps = mapOf("Carrot stretches" to "3"), po = mapOf("Carrot stretches" to "daily"))
        assertEquals("Carrot stretches: 3 sets of 5 reps, daily", v.planLine("Carrot stretches"))
        assertEquals("Poles: each side", v.planLine("Poles"))
        assertEquals("1 set of 1 rep", Visit(pr = mapOf("x" to "1"), ps = mapOf("x" to "1")).planLine("x").substringAfter(": "))
        val back = Json.visitFromJson(Json.visitToJson(v))
        assertEquals(v.pr, back.pr); assertEquals(v.ps, back.ps)
    }

    @Test fun narrowHoofPlacementBecomesPlaiting() {
        val o = Json.visitToJson(Visit(t = mapOf("walk|narrow hoof placement" to true)))
        val v = Json.visitFromJson(o)
        assertTrue(v.on("walk|plaiting"))
        assertTrue("plaiting" in Cfg.GENERAL_OBS)
        assertFalse("narrow hoof placement" in com.erl.gaitkeeper.logic.gaitFindings(Visit(), "lungeL"))
    }

    @Test fun gaitFindingsAlwaysReported() {
        val v = Visit(d = "x", s = mapOf("trotS" to 2, "walk" to 0), t = mapOf(
            "trotS|LF" to true, "trotS|head nod" to true, "walk|plaiting" to true, "lungeL|plaiting" to true,
        ))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val clin = Reports.clinical(ctx)
        assertTrue(clin, clin.contains("- Trot in hand (straight): 2/5 LF; findings: head nod"))
        assertTrue(clin, clin.contains("- Walk in hand (straight): 0/5; findings: plaiting."))
        assertTrue(clin, clin.contains("- Circle – left rein: not graded; findings: plaiting."))
        val own = Reports.ownerSummary(ctx)
        assertTrue(own, own.contains("• Walk: I noticed plaiting (placing one foot in front of the other)."))
        assertTrue(own, own.contains("• Circle on the left rein: I noticed plaiting"))
        assertTrue(own, own.contains("stiffness in the left front leg, with a head nod"))
    }

    @Test fun headCarriageNeedsNoLimb() {
        val v = Visit(d = "x", s = mapOf("trotS" to 0), t = mapOf("trotS|high head carriage" to true, "trotS|holds back rigid" to true))
        val own = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(own, own.contains("• Trot in a straight line: I noticed a high head carriage and a tendency to hold the back rigid."))
    }

    @Test fun muscleToneInReports() {
        val v = Visit(d = "x", s = mapOf(
            "p_thoracic_L" to 2, "tn_p_thoracic_L" to 2, "tn_p_thoracic_R" to 1,
            "tn_p_gluteal_L" to -1,
        ))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val clin = Reports.clinical(ctx)
        assertTrue(clin, clin.contains("- Tone: Bilateral caudal trapezius increased tone L>R (2/4, 1/4); Left gluteals reduced tone."))
        val own = Reports.ownerSummary(ctx)
        assertTrue(own, own.contains("• Back: tender toward the left withers, tight both sides."))
        assertTrue(own, own.contains("• Hindquarters: low tone on the left."))
    }

    @Test fun retiredVentralScoresDropOnNextVisit() {
        val last = Visit(d = "1 Dec", s = mapOf("p_h_rec_L" to 2, "tn_p_h_rec_L" to 1, "p_h_add_L" to 1), t = mapOf("p_h_rec_L|heat" to true))
        val next = carryForward(last, "9 Dec")!!
        assertFalse("p_h_rec_L" in next.s); assertFalse("tn_p_h_rec_L" in next.s); assertTrue(next.t.isEmpty())
        assertEquals(1, next.s["p_h_add_L"])
    }

    @Test fun tmjOnRomAndHoofFindingsInConformation() {
        val v = Visit(d = "x", s = mapOf("tmjL" to 2), t = mapOf("cf_fetFL|long toe" to true, "cf_fetHR|boxy" to true))
        val c = Reports.clinical(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(c, c.contains("Left TMJ reduced range 2/3"))
        assertTrue(c, c.contains("Left fore hoof: long toe"))
        assertTrue(c, c.contains("Right hind hoof: boxy"))
        val next = carryForward(Visit(d = "1", s = mapOf("p_tmj_L" to 2)), "2")!!
        assertFalse("p_tmj_L" in next.s)
    }

    @Test fun tendonLocationAndExtensor() {
        val v = Visit(d = "x", s = mapOf("p_t_LF_SDFT" to 2, "p_t_RH_EXT" to 1), t = mapOf("p_t_LF_SDFT|proximal" to true, "p_t_LF_SDFT|heat" to true))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val c = Reports.clinical(ctx)
        assertTrue(c, c.contains("Left fore SDFT pain on palpation 2/3 [L: proximal, heat]"))
        assertTrue(c, c.contains("Right hind extensor tendon pain on palpation 1/3"))
        assertTrue(Reports.ownerSummary(ctx).contains("right hind extensor tendon"))
    }

    @Test fun trendDirection() {
        assertEquals(Trend.BETTER, Trend.of(listOf(badness("p_x_L", 1) - badness("p_x_L", 2))))
        assertEquals(Trend.WORSE, Trend.of(listOf(badness("tn_p_x_L", -1) - badness("tn_p_x_L", 0))))
        assertEquals(Trend.BETTER, Trend.of(listOf(badness("cervL", 3) - badness("cervL", 1))))  // flank beats shoulder
        assertEquals(Trend.NONE, Trend.of(listOf(-1, 1)))  // mixed shows nothing for now
        assertEquals(Trend.NONE, Trend.of(listOf(0, 0)))
    }

    @Test fun muscleNotesPhysioOnly() {
        val v = Visit(d = "x", s = mapOf("p_lneck_L" to 2), mn = mapOf("p_lneck_L" to "brachiocephalicus"))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        assertTrue(Reports.clinical(ctx).contains("- Muscles specified: Left lower neck: brachiocephalicus."))
        assertFalse(Reports.ownerSummary(ctx).contains("brachiocephalicus"))
        val back = Json.visitFromJson(Json.visitToJson(v))
        assertEquals("brachiocephalicus", back.mn["p_lneck_L"])
    }

    @Test fun thoracicLiftIsOneGrade() {
        val v = Visit(d = "x", s = mapOf("thliftC" to 2), t = mapOf("thliftC|resistant" to true))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        assertTrue(Reports.clinical(ctx).contains("- Thoracic lift reduced 2/3 [resistant]."))
        assertTrue(Reports.ownerSummary(ctx).contains("• Back: stiff. Reduced: back lift (resistant)."))
    }

    @Test fun pelvicFlexionInReports() {
        val ctx = VisitContext(horse, emptyList(), Visit(), Visit(d = "x", s = mapOf("pelflexC" to 3)))
        assertTrue(Reports.clinical(ctx).contains("- Pelvic flexion reduced 3/3."))
        assertTrue(Reports.ownerSummary(ctx).contains("• Back: stiff. Reduced: pelvic flexion."))
    }

    @Test fun ownerOverallLine() {
        val v = Visit(d = "x", s = mapOf("hockL" to 2, "p_thoracic_L" to 1, "p_thoracic_R" to 1))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("In short: Star is doing okay today, with some stiffness mainly in her left hock and some tenderness mainly around her withers."))
        val clear = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), Visit(d = "x")))
        assertTrue(clear, clear.contains("In short: Star is looking really well today, with nothing of concern found."))
        val prev = Visit(d = "a", s = mapOf("hockL" to 3))
        val better = Reports.ownerSummary(VisitContext(horse, listOf(prev), prev, Visit(d = "b", s = mapOf("hockL" to 1))))
        assertTrue(better, better.contains("In short: Star is doing pretty well and has improved since last time, with some stiffness mainly in her left hock."))
    }

    @Test fun lateVisitGoesInDateOrder() {
        val day = { n: Int -> java.time.LocalDate.of(2026, 12, n) }
        val visits = listOf(1, 5, 9).map { Visit(d = "$it Dec", iso = com.erl.gaitkeeper.data.isoFor(day(it))) }
        assertEquals(day(5), com.erl.gaitkeeper.data.visitDay(visits[1]))
        assertEquals(2, com.erl.gaitkeeper.data.visitSlot(visits, day(7)))
        assertEquals(2, com.erl.gaitkeeper.data.visitSlot(visits, day(5)))
        assertEquals(3, com.erl.gaitkeeper.data.visitSlot(visits, day(10)))
        assertEquals(0, com.erl.gaitkeeper.data.visitSlot(visits, java.time.LocalDate.of(2026, 11, 30)))
        // an undated old visit keeps its place
        assertEquals(1, com.erl.gaitkeeper.data.visitSlot(listOf(Visit(d = "9 Dec")), day(1)))
    }

    @Test fun lateVisitReportGivesDateNotToday() {
        val p = Patient(id = "p", name = "Star", sex = "mare")
        val r = Reports.ownerSummary(com.erl.gaitkeeper.logic.VisitContext(p, emptyList(), Visit(), Visit(d = "8 Dec"), late = true))
        assertTrue(r, r.contains("to see Star.\n\nIn short:"))
        assertFalse(r, r.contains("today"))
    }

    @Test fun recentUpdatesInReportsAndStartBlank() {
        val v = Visit(d = "x", ru = "Slipped at a show", s = mapOf("trotS" to 0))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val c = Reports.clinical(ctx)
        assertTrue(c, c.contains("\n\nRECENT UPDATES\nSlipped at a show\n\nKEY FINDINGS"))
        val own = Reports.ownerSummary(ctx)
        assertTrue(own, own.contains("\n\nRecent updates: Slipped at a show.\n\n"))
        assertFalse(Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), Visit(d = "x"))).contains("Recent updates"))
        assertEquals("Slipped at a show", Json.visitFromJson(Json.visitToJson(v)).ru)
        assertEquals("", carryForward(v, "y").ru)
        assertFalse(Reports.clinical(VisitContext(horse, emptyList(), Visit(), Visit(d = "x"))).contains("RECENT UPDATES"))
    }

    @Test fun neckBendIsAPalpationBullet() {
        fun own(l: Int, r: Int) = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), Visit(d = "x", s = mapOf("cervL" to l, "cervR" to r, "hockL" to 1))))
        val a = own(3, 1)
        assertTrue(a, a.contains("Left hock: stiffness.\n• Neck bend: struggles more to the right than the left.\n\n"))
        assertTrue(own(1, 2).contains("• Neck bend: struggles more to the left than the right."))
        assertTrue(own(2, 2).contains("• Neck bend: slightly restricted on both sides."))
        assertTrue(own(1, 1).contains("• Neck bend: restricted on both sides."))
        assertTrue(own(0, 2).contains("• Neck bend: slightly restricted on the right."))
        assertFalse(own(3, 3).contains("Neck bend"))
        assertFalse(own(0, 0).contains("Neck bend"))
    }

    @Test fun jointPalpationInBothReports() {
        val v = Visit(d = "x", t = listOf("pj_hock_L|effusion", "pj_hock_L|heat", "pj_fetF_L|windgalls", "pj_fetF_R|windgalls").associateWith { true })
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val c = Reports.clinical(ctx)
        assertTrue(c, c.contains("- Joints: Left fore fetlock: windgalls; Right fore fetlock: windgalls; Left hock: effusion, heat."))
        assertFalse(c, c.contains("No significant findings"))
        val o = Reports.ownerSummary(ctx)
        assertTrue(o, o.contains("• Left hock: joint swelling and warmth."))
        assertTrue(o, o.contains("• Front fetlock: soft swellings (windgalls) on both sides."))
        assertTrue(o, o.contains("some changes felt around") && o.contains("left hock") && !o.contains("nothing of concern"))
        assertTrue(carryForward(v, "y").on("pj_hock_L|effusion"))
    }

    @Test fun physioReportExplainsPreviousScores() {
        val last = Visit(d = "30 Nov", s = mapOf("hockL" to 1))
        val c = Reports.clinical(VisitContext(horse, listOf(last), last, Visit(d = "x", s = mapOf("hockL" to 2))))
        assertTrue(c, c.contains("Comparison with the previous visit (30 Nov): where a score has changed"))
        assertTrue(c, c.contains("\n\nGrading scales are listed at the end of this report."))
        assertFalse(Reports.clinical(VisitContext(horse, emptyList(), Visit(), Visit(d = "x"))).contains("previous visit"))
    }

    @Test fun ownerBackIsOneBullet() {
        val v = Visit(d = "x", s = mapOf("p_thor3_L" to 2, "p_e_t1_C" to 1, "latflexL" to 1, "thliftC" to 1, "tn_p_thor3_L" to 1))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Back: tender and tight toward the left mid back; stiff on mobilisation of the mid back. Reduced: back lift and bending to the left."))
        assertEquals(o, 1, Regex("Back").findAll(o).count { o.substring(it.range.first - 2, it.range.first) == "• " })
        assertFalse(o, o.contains("Back lift:") || o.contains("bending sideways"))
        // gone since last time
        val o2 = Reports.ownerSummary(VisitContext(horse, listOf(v), v, Visit(d = "y")))
        assertTrue(o2, o2.contains("Her back has settled since last time.") && !o2.contains("• Settled"))
    }

    @Test fun ownerShortStridePerLeg() {
        fun own(vararg t: String, x: List<Extra> = emptyList()) = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(),
            Visit(d = "x", s = mapOf("trotS" to 2), t = t.associateWith { true }, x = mapOf("trotS" to x))))
        val a = own("trotS|LH", "trotS|short stride")
        assertTrue(a, a.contains("stiffness in the left hind leg, with a shorter stride in the left hind leg."))
        val b = own("trotS|LH", "trotS|short stride", x = listOf(Extra("RH", 2, mapOf("short stride" to true))))
        assertTrue(b, b.contains("with stiffness through the hindquarters."))
        val c = own("trotS|LF", "trotS|RF", "trotS|short stride")
        assertTrue(c, c.contains("with stiffness through the forequarters."))
        val d = own("trotS|LF", "trotS|short stride", x = listOf(Extra("RH", 1, mapOf("short stride" to true))))
        assertTrue(d, d.contains("a shorter stride in the left front and right hind legs"))
    }

    @Test fun ownerBackNamesEachPart() {
        val v = Visit(d = "x", s = mapOf("p_e_wi_C" to 1, "p_lumbar_R" to 2, "p_e_lu2_C" to 1, "tn_p_thor3_L" to -1))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Back: low tone on the left in the mid back; tender toward the right lower back; stiff on mobilisation of the withers and lower back."))
    }

    @Test fun ownerNeckNamesEachPart() {
        val v = Visit(d = "x", s = mapOf("p_uneck_L" to 1, "p_e_c12_L" to 1, "p_lneck_R" to 2, "p_lneck_L" to 2, "p_e_c56_R" to 1, "cervL" to 3, "cervR" to 2))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Neck: tender toward the left upper neck; tender on both sides of the lower neck; stiff when mobilising the upper neck to the left and the lower neck to the right. Bending: struggles more to the right than the left."))
        assertFalse(o, o.contains("• Neck bend"))
    }

    @Test fun ownerNeckMobilisingGroupsBySide() {
        val v = Visit(d = "x", s = mapOf("p_e_c12_L" to 1, "p_e_c34_L" to 2, "p_e_c56_L" to 1, "p_e_c56_R" to 1))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Neck: stiff when mobilising the upper and mid neck to the left and the lower neck bilaterally."))
    }

    @Test fun ownerChangesGoInShort() {
        val last = Visit(d = "1 Dec", s = mapOf("trotS" to 3, "p_uneck_L" to 1))
        val o = Reports.ownerSummary(VisitContext(horse, listOf(last), last, Visit(d = "8 Dec", s = mapOf("trotS" to 1))))
        assertTrue(o, o.contains("Thanks for having me out to see Star today.\n\nIn short: "))
        assertTrue(o, o.contains("Her movement is looking better than at the last visit. Her neck has settled since last time.\n"))
        assertFalse(o, o.contains("8 Dec") || o.contains("Good news first"))
    }

    @Test fun lastVisitSummaryForPatientsList() {
        val v1 = Visit(d = "1 Dec", s = mapOf("trotS" to 3))
        val v2 = Visit(d = "8 Dec", s = mapOf("trotS" to 2), m = listOf("Massage"), ru = "Slipped at a show.")
        val sum = Reports.lastVisitSummary(horse.copy(visits = listOf(v1, v2))).toMap()
        assertEquals(listOf("Recent updates", "Key findings", "Treatment", "Plan").filter { it != "Plan" }, sum.keys.toList())
        assertEquals(listOf("Slipped at a show."), sum["Recent updates"])
        assertTrue(sum.toString(), sum["Key findings"]!!.first().startsWith("Overall lameness improved since last visit"))
        assertEquals(listOf("Massage."), sum["Treatment"])
        assertTrue(Reports.lastVisitSummary(horse.copy(visits = emptyList())).isEmpty())
    }

    @Test fun driftingIsAGeneralGaitFinding() {
        assertTrue("drifting" in Cfg.GENERAL_OBS && "drifting" in Cfg.NO_LIMB_OBS)
        assertFalse(gaitFindings(Visit(), "trotS").any { it in Cfg.GENERAL_OBS })
        val v = Visit(d = "x", t = mapOf("trotS|drifting" to true))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("I noticed her tending to drift the hindquarter."))
        val left = v.copy(pc = mapOf("trotS|drift" to "left"))
        val o2 = Reports.ownerSummary(VisitContext(horse.copy(sex = "gelding"), emptyList(), Visit(), left))
        assertTrue(o2, o2.contains("I noticed him tending to drift the hindquarter to the left."))
        assertTrue(Reports.clinical(VisitContext(horse, emptyList(), Visit(), left)).contains("drifting (hindquarter to the left)"))
        assertTrue(Reports.clinical(VisitContext(horse, emptyList(), Visit(), v)).contains("drifting"))
    }

    @Test fun ownerGaitWithoutLegSaysNoMore() {
        val v = Visit(d = "x", s = mapOf("trotS" to 2), t = mapOf("trotS|drifting" to true), pc = mapOf("trotS|drift" to "right"))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Trot in a straight line: stiffness, with her tending to drift the hindquarter to the right."))
        assertFalse(o, o.contains("no single leg"))
    }

    @Test fun ownerSaysWhichSideHasMore() {
        val v = Visit(d = "x", s = mapOf(
            "p_gluteal_L" to 2, "p_gluteal_R" to 1, "hockL" to 1, "hockR" to 2,
            "p_e_c56_L" to 1, "p_e_c56_R" to 2, "latflexL" to 2, "latflexR" to 1, "p_lumbar_L" to 1, "p_lumbar_R" to 3,
        ))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("tender on both sides, more tenderness to the left"))
        assertTrue(o, o.contains("• Hock: stiffness on both sides, more stiffness to the right."))
        assertTrue(o, o.contains("stiff when mobilising the lower neck bilaterally, more stiffness to the right"))
        assertTrue(o, o.contains("tender on both sides of the lower back, more tenderness to the right"))
        assertTrue(o, o.contains("Reduced: bending to both sides, more stiffness to the left."))
        assertFalse(o, o.contains("worse than right") || o.contains("mostly toward"))
    }

    @Test fun ownerJoinsToneWithTenderness() {
        val v = Visit(d = "x", s = mapOf("p_thor3_L" to 1, "p_thor3_R" to 1, "tn_p_thor3_L" to 1, "tn_p_thor3_R" to 1,
            "p_gluteal_L" to 1, "p_gluteal_R" to 1, "tn_p_gluteal_L" to 1, "tn_p_gluteal_R" to 1))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Back: tender and tight on both sides of the mid back."))
        assertTrue(o, o.contains(": tender and tight on both sides."))
    }

    @Test fun ownerJointPalpationAndRomShareABullet() {
        val v = Visit(d = "x", s = mapOf("fetHR" to 1, "hockL" to 1, "hockR" to 2), t = mapOf("pj_fetH_R|effusion" to true, "pj_hock_L|heat" to true))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("• Right hind fetlock: " ))
        assertTrue(o, Regex("• Right hind fetlock: stiffness and [^\\n]+\\.").containsMatchIn(o))
        assertFalse(o, o.contains("• Hind fetlock"))
        assertTrue(o, Regex("• Hock: stiffness on both sides, more stiffness to the right; [^\\n]+ on the left\\.").containsMatchIn(o))
    }

    @Test fun toneGradeFourIsExtremeTension() {
        assertEquals(4, Cfg.TONE_MAX)
        assertEquals("Extreme", Cfg.TONE_NAMES[Cfg.TONE_MAX - 1])
        val v = Visit(d = "x", s = mapOf(
            "tn_p_thoracic_L" to 4, "tn_p_thoracic_R" to 2,
            "p_thor3_L" to 1, "p_thor3_R" to 1, "tn_p_thor3_L" to 4, "tn_p_thor3_R" to 4,
            "p_gluteal_L" to 2, "tn_p_gluteal_L" to 4, "tn_p_gluteal_R" to 1,
        ))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val clin = Reports.clinical(ctx)
        assertTrue(clin, clin.contains("Bilateral caudal trapezius increased tone L>R (4/4, 2/4)"))
        assertTrue(clin, clin.contains("Bilateral thoracic epaxials increased tone (4/4)"))
        assertTrue(clin, clin.contains("4 extreme tension"))
        val own = Reports.ownerSummary(ctx)
        assertTrue(own, own.contains("• Back: extremely tight on the left, tight on the right in the withers; tender and extremely tight on both sides of the mid back."))
        assertTrue(own, own.contains("• Hindquarters: tender on the left; extremely tight on the left; tight on the right."))
        // existing grades keep their meaning and wording
        val old = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), Visit(d = "x", s = mapOf("p_thor3_L" to 1, "tn_p_thor3_L" to 3))))
        assertTrue(old, old.contains("• Back: tender and tight toward the left mid back."))
        // tone +4 survives a backup round trip and counts as worse than +3
        val back = Json.parseBackup(Json.backup(listOf(horse.copy(visits = listOf(v)))))
        assertEquals(4, back.single().visits.single().s["tn_p_thor3_L"])
        assertEquals(Trend.WORSE, Trend.of(listOf(badness("tn_p_x_L", 4) - badness("tn_p_x_L", 3))))
    }

    @Test fun spinePainDiscomfortFinding() {
        assertTrue(Cfg.SPINE_PAIN in Cfg.DTAGS)
        val v = Visit(d = "x", s = mapOf("p_e_t1_C" to 1, "p_e_lu_C" to 2), t = mapOf(
            "p_e_t1_C|pain/discomfort" to true, "p_e_wi_C|pain/discomfort" to true, "p_e_c12_L|pain/discomfort" to true,
        ))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val clin = Reports.clinical(ctx)
        assertTrue(clin, clin.contains("Mid-thoracic (T9–T13) reduced mobility 1/3 [pain/discomfort]"))
        assertTrue(clin, clin.contains("Withers (T2–T8) [pain/discomfort]"))
        assertTrue(clin, clin.contains("Left C1-C2 / poll [L: pain/discomfort]"))
        val own = Reports.ownerSummary(ctx)
        assertTrue(own, own.contains("• Back: stiff and uncomfortable on mobilisation of the mid back; stiff on mobilisation of the lower back; uncomfortable on mobilisation of the withers."))
        assertEquals(own, 1, Regex("• Back").findAll(own).count())
        assertTrue(own, own.contains("• Neck: uncomfortable when mobilising the upper neck to the left."))
        // saves and reloads
        val back = Json.parseBackup(Json.backup(listOf(horse.copy(visits = listOf(v)))))
        assertTrue(back.single().visits.single().on("p_e_t1_C|pain/discomfort"))
    }

    @Test fun keyFindingsLeadOwnerSummary() {
        val v = Visit(d = "x", s = mapOf("trotS" to 2, "lungeL" to 1, "p_thor3_L" to 2, "p_gluteal_R" to 1, "hockL" to 2, "p_t_LF_SDFT" to 1),
            t = mapOf("trotS|LF" to true, "lungeL|LH" to true),
            kf = listOf("trotS", "p_thor3_L", "hockL"))
        val ctx = VisitContext(horse, emptyList(), Visit(), v)
        val o = Reports.ownerSummary(ctx)
        val keyAt = o.indexOf("Key findings:\n")
        assertTrue(o, keyAt > 0)
        val keyBlock = o.substring(keyAt).substringBefore("\n\n")
        assertTrue(keyBlock, keyBlock.contains("• Trot in a straight line: stiffness in the left front leg."))
        assertTrue(keyBlock, keyBlock.contains("• Back: tender toward the left mid back."))
        assertTrue(keyBlock, keyBlock.contains("• Left hock: stiffness."))
        // key findings come before the gait section and aren't repeated below
        assertTrue(o, keyAt < o.indexOf("Gait assessment:"))
        assertEquals(o, 1, Regex("Trot in a straight line").findAll(o).count())
        assertEquals(o, 1, Regex("• Back").findAll(o).count())
        assertTrue(o, o.contains("Gait assessment:\n• Circle on the left rein"))
        assertTrue(o, o.contains("Palpation assessment:\n• Hindquarters: tender on the right."))
        assertTrue(o, o.contains("I also picked up some sensitivity in the left fore"))
        // physio report names them first under KEY FINDINGS, and the patients-list summary picks that up
        val clin = Reports.clinical(ctx)
        assertTrue(clin, clin.contains("KEY FINDINGS\n- ★ Physio's key findings: Trot in hand (straight); Left thoracic epaxials; Left hock (ROM)."))
        val p = horse.copy(visits = listOf(v))
        assertTrue(Reports.lastVisitSummary(p).first { it.first == "Key findings" }.second.first().startsWith("★ Physio's key findings"))
    }

    @Test fun keyFindingBucketsAndWholeSectionMoves() {
        assertEquals("gait:walk", Reports.ownerBucket("walk"))
        assertEquals("back", Reports.ownerBucket("p_thoracic_R"))
        assertEquals("back", Reports.ownerBucket("p_e_t1_C"))
        assertEquals("back", Reports.ownerBucket("thliftC"))
        assertEquals("neck", Reports.ownerBucket("p_e_c12_L"))
        assertEquals("neck", Reports.ownerBucket("cervL"))
        assertEquals("joint:hock", Reports.ownerBucket("pj_hock_L"))
        assertEquals("joint:hock", Reports.ownerBucket("hockR"))
        assertEquals("area:hindquarters", Reports.ownerBucket("p_gluteal_L"))
        assertEquals("area:pelvis", Reports.ownerBucket("p_e_tc_L"))
        assertEquals("tendons", Reports.ownerBucket("p_t_RH_SL"))
        // spine pain starred: the Back bullet leads; palpation heading goes when nothing else is left
        val v = Visit(d = "x", t = mapOf("p_e_t1_C|pain/discomfort" to true, "p_t_LF_SDFT|heat" to true), s = mapOf("p_t_LF_SDFT" to 2),
            kf = listOf("p_e_t1_C", "p_t_LF_SDFT"))
        val o = Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v))
        assertTrue(o, o.contains("Key findings:\n• Back: uncomfortable on mobilisation of the mid back.\n• Tendons: some sensitivity in the left fore"))
        assertFalse(o, o.contains("Palpation assessment:"))
        assertFalse(o, o.contains("I also picked up"))
    }

    @Test fun keyFindingsSaveButDontCarryForward() {
        val v = Visit(d = "x", s = mapOf("hockL" to 1), kf = listOf("hockL"))
        val back = Json.parseBackup(Json.backup(listOf(horse.copy(visits = listOf(v))))).single().visits.single()
        assertEquals(listOf("hockL"), back.kf)
        assertTrue(back.isKey("hockL"))
        // older backups have no kf: nothing starred
        assertTrue(Json.parseBackup(prototypeBackup).single().visits.single().kf.isEmpty())
        val next = carryForward(v, "y")
        assertTrue(next.kf.isEmpty()); assertEquals(1, next.s["hockL"])
        // no stars, no section
        assertFalse(Reports.ownerSummary(VisitContext(horse, emptyList(), Visit(), v.copy(kf = emptyList()))).contains("Key findings"))
    }
}
