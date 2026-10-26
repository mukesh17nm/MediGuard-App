import os
import sys
from reportlab.lib.pagesizes import letter
from reportlab.lib import colors
from reportlab.lib.styles import getSampleStyleSheet, ParagraphStyle
from reportlab.platypus import (
    SimpleDocTemplate, Paragraph, Spacer, Table, TableStyle, PageBreak, KeepTogether, HRFlowable, Preformatted
)
from reportlab.pdfgen import canvas

# Define custom Canvas for dynamic "Page X of Y" and Running Headers/Footers
class NumberedCanvas(canvas.Canvas):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self._saved_page_states = []

    def showPage(self):
        self._saved_page_states.append(dict(self.__dict__))
        self._startPage()

    def save(self):
        num_pages = len(self._saved_page_states)
        for state in self._saved_page_states:
            self.__dict__.update(state)
            self.draw_page_decorations(num_pages)
            super().showPage()
        super().save()

    def draw_page_decorations(self, page_count):
        if self._pageNumber == 1:
            # Suppress header and footer on cover page
            return

        self.saveState()
        self.setFont("Helvetica-Bold", 8)
        self.setFillColor(colors.HexColor("#1E3A8A"))

        # Running Header
        self.drawString(54, letter[1] - 36, "MEDIGUARD")
        self.setFont("Helvetica", 8)
        self.setFillColor(colors.HexColor("#64748B"))
        self.drawString(110, letter[1] - 36, "|   Complete Architecture, Engineering Documentation & Viva Revision Guide")
        self.setStrokeColor(colors.HexColor("#CBD5E1"))
        self.setLineWidth(0.6)
        self.line(54, letter[1] - 42, letter[0] - 54, letter[1] - 42)

        # Running Footer
        page_str = f"Page {self._pageNumber} of {page_count}"
        self.drawRightString(letter[0] - 54, 30, page_str)
        self.drawString(54, 30, "MediGuard Android Health System  •  Confidential Academic Defense Documentation")
        self.line(54, 40, letter[0] - 54, 40)

        self.restoreState()

def build_pdf(filename="MediGuard_Complete_Project_Documentation_and_Viva_Guide.pdf"):
    doc = SimpleDocTemplate(
        filename,
        pagesize=letter,
        leftMargin=54,
        rightMargin=54,
        topMargin=54,
        bottomMargin=54
    )

    styles = getSampleStyleSheet()

    # Custom Color Palette
    PRIMARY = colors.HexColor("#1E3A8A")     # Navy Blue
    SECONDARY = colors.HexColor("#0D9488")   # Teal
    TEXT_DARK = colors.HexColor("#1E293B")   # Slate 800
    TEXT_MUTED = colors.HexColor("#64748B")  # Slate 500
    BG_LIGHT = colors.HexColor("#F8FAFC")    # Slate 50
    BORDER_LIGHT = colors.HexColor("#E2E8F0")# Slate 200

    # Typography Styles
    style_cover_title = ParagraphStyle(
        'CoverTitle',
        parent=styles['Normal'],
        fontName='Helvetica-Bold',
        fontSize=28,
        leading=34,
        textColor=PRIMARY,
        alignment=0,
        spaceAfter=10
    )

    style_cover_subtitle = ParagraphStyle(
        'CoverSubtitle',
        parent=styles['Normal'],
        fontName='Helvetica',
        fontSize=13,
        leading=18,
        textColor=TEXT_MUTED,
        spaceAfter=25
    )

    style_h1 = ParagraphStyle(
        'Header1',
        parent=styles['Normal'],
        fontName='Helvetica-Bold',
        fontSize=15,
        leading=20,
        textColor=PRIMARY,
        spaceBefore=16,
        spaceAfter=8,
        keepWithNext=True
    )

    style_h2 = ParagraphStyle(
        'Header2',
        parent=styles['Normal'],
        fontName='Helvetica-Bold',
        fontSize=11.5,
        leading=15,
        textColor=SECONDARY,
        spaceBefore=11,
        spaceAfter=5,
        keepWithNext=True
    )

    style_h3 = ParagraphStyle(
        'Header3',
        parent=styles['Normal'],
        fontName='Helvetica-Bold',
        fontSize=9.5,
        leading=13,
        textColor=TEXT_DARK,
        spaceBefore=7,
        spaceAfter=3,
        keepWithNext=True
    )

    style_body = ParagraphStyle(
        'Body',
        parent=styles['Normal'],
        fontName='Helvetica',
        fontSize=8.5,
        leading=12.5,
        textColor=TEXT_DARK,
        spaceAfter=5
    )

    style_callout = ParagraphStyle(
        'Callout',
        parent=styles['Normal'],
        fontName='Helvetica-Oblique',
        fontSize=8,
        leading=11.5,
        textColor=PRIMARY,
        spaceBefore=3,
        spaceAfter=3
    )

    style_code = ParagraphStyle(
        'CodeStyle',
        parent=styles['Normal'],
        fontName='Courier',
        fontSize=7,
        leading=9.5,
        textColor=TEXT_DARK
    )

    style_table_cell = ParagraphStyle(
        'TableCell',
        parent=styles['Normal'],
        fontName='Helvetica',
        fontSize=7.5,
        leading=10,
        textColor=TEXT_DARK
    )

    style_table_cell_bold = ParagraphStyle(
        'TableCellBold',
        parent=style_table_cell,
        fontName='Helvetica-Bold',
        textColor=PRIMARY
    )

    style_table_header = ParagraphStyle(
        'TableHeader',
        parent=styles['Normal'],
        fontName='Helvetica-Bold',
        fontSize=8,
        leading=11,
        textColor=colors.white
    )

    style_qa_q = ParagraphStyle(
        'QAQuestion',
        parent=styles['Normal'],
        fontName='Helvetica-Bold',
        fontSize=9,
        leading=12.5,
        textColor=PRIMARY,
        spaceBefore=6,
        spaceAfter=2,
        keepWithNext=True
    )

    style_qa_a = ParagraphStyle(
        'QAAnswer',
        parent=style_body,
        leftIndent=10,
        spaceAfter=5
    )

    def make_callout(text, title=None, border_color=PRIMARY, bg_color=BG_LIGHT):
        content = []
        if title:
            content.append(Paragraph(f"<b>{title}</b>", style_h3))
        content.append(Paragraph(text, style_body))
        t = Table([[content]], colWidths=[letter[0] - 108])
        t.setStyle(TableStyle([
            ('BACKGROUND', (0,0), (-1,-1), bg_color),
            ('BOX', (0,0), (-1,-1), 1, border_color),
            ('TOPPADDING', (0,0), (-1,-1), 6),
            ('BOTTOMPADDING', (0,0), (-1,-1), 6),
            ('LEFTPADDING', (0,0), (-1,-1), 9),
            ('RIGHTPADDING', (0,0), (-1,-1), 9),
        ]))
        return t

    def make_code_box(code_text):
        p = Preformatted(code_text.strip(), style_code)
        t = Table([[p]], colWidths=[letter[0] - 108])
        t.setStyle(TableStyle([
            ('BACKGROUND', (0,0), (-1,-1), colors.HexColor("#F1F5F9")),
            ('BOX', (0,0), (-1,-1), 0.5, colors.HexColor("#CBD5E1")),
            ('TOPPADDING', (0,0), (-1,-1), 5),
            ('BOTTOMPADDING', (0,0), (-1,-1), 5),
            ('LEFTPADDING', (0,0), (-1,-1), 8),
            ('RIGHTPADDING', (0,0), (-1,-1), 8),
        ]))
        return t

    story = []

    # =========================================================================
    # COVER PAGE
    # =========================================================================
    story.append(Spacer(1, 30))
    story.append(HRFlowable(width="100%", thickness=4, color=SECONDARY, spaceBefore=0, spaceAfter=16))
    story.append(Paragraph("MEDIGUARD", style_cover_title))
    story.append(Paragraph("Smart Medication Adherence, Prescription Intelligence & Clinical Assistant System", style_cover_subtitle))
    
    cover_meta = """
    <b>Degree:</b> Bachelor of Engineering in Computer Science & Engineering (B.E. CSE)<br/>
    <b>Domain:</b> Mobile Application Development (Android) • Healthcare Informatics • Applied AI<br/>
    <b>Architecture:</b> Android Clean MVVM • Offline-First Room Persistence • Supabase Cloud RAG<br/>
    <b>Target Environment:</b> Android 8.0+ (API 26) to Android 14+ (API 34) • Kotlin 1.9.22 • Jetpack<br/>
    <b>Author / Candidate:</b> Final Year B.E. CSE Student<br/>
    <b>Institution:</b> Department of Computer Science and Engineering<br/>
    <b>Academic Year:</b> 2025 – 2026<br/>
    <b>Documentation Version:</b> 1.0 (Production-Verified Codebase Audit)
    """
    story.append(make_callout(cover_meta, "ACADEMIC PROJECT VIVA DEFENSE MANUAL", PRIMARY, colors.HexColor("#EFF6FF")))
    story.append(Spacer(1, 16))

    exec_summary = (
        "<b>Project Abstract & Purpose:</b> MediGuard is an offline-first, cloud-synchronized Android medical management "
        "and adherence assistant designed to eradicate unintentional patient medication non-adherence, prevent dangerous drug-drug "
        "interactions, and empower patients with accessible clinical intelligence. Built using native Kotlin, Android Jetpack, "
        "Room Database (SQLite), Supabase PostgreSQL backend with Row Level Security (RLS), on-device Google ML Kit Optical Character "
        "Recognition (OCR), and Google Gemini 2.5 Multimodal Artificial Intelligence integrated with openFDA clinical Retrieval-Augmented "
        "Generation (RAG), MediGuard provides an end-to-end bridge between complex physician prescriptions and safe, punctual patient medication schedules."
    )
    story.append(Paragraph(exec_summary, style_body))
    story.append(Spacer(1, 18))

    doc_breakdown = [
        [Paragraph("<b>Component</b>", style_table_header), Paragraph("<b>Verified Implementation Details</b>", style_table_header)],
        [Paragraph("Programming Language", style_table_cell_bold), Paragraph("100% Kotlin (v1.9.22), JVM 17 bytecode target, Coroutines 1.7.3 & Flow", style_table_cell)],
        [Paragraph("UI Framework", style_table_cell_bold), Paragraph("Android XML Layouts, Material Design 3 (M3), ViewBinding & DataBinding", style_table_cell)],
        [Paragraph("Software Architecture", style_table_cell_bold), Paragraph("Model-View-ViewModel (MVVM) + Repository Pattern with Room & Supabase DataSources", style_table_cell)],
        [Paragraph("Local Storage Engine", style_table_cell_bold), Paragraph("Android Room 2.6.1 ORM over SQLite (Database Version 8, 6 Entities, Automated Migrations)", style_table_cell)],
        [Paragraph("Remote Cloud Backend", style_table_cell_bold), Paragraph("Supabase (PostgreSQL 15+, GoTrue Auth, PostgREST, Storage Buckets, Realtime, Edge Functions)", style_table_cell)],
        [Paragraph("AI / LLM Intelligence", style_table_cell_bold), Paragraph("Google Gemini 2.5 Flash / Flash-Lite API (multimodal clinical reasoning) + openFDA Vector RAG", style_table_cell)],
        [Paragraph("OCR Vision Processing", style_table_cell_bold), Paragraph("Google ML Kit Text Recognition v16.0.0 (100% On-Device, Low-latency offline extraction)", style_table_cell)],
        [Paragraph("Background Execution", style_table_cell_bold), Paragraph("Android AlarmManager (Exact Alarms: setExactAndAllowWhileIdle) + WorkManager (SyncWorker)", style_table_cell)],
        [Paragraph("Security & Privacy", style_table_cell_bold), Paragraph("PostgreSQL Row Level Security (RLS), Storage path isolation, BCrypt/JWT, Role-based Access", style_table_cell)],
    ]
    t_summary = Table(doc_breakdown, colWidths=[140, letter[0] - 108 - 140])
    t_summary.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'MIDDLE'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 6),
        ('RIGHTPADDING', (0,0), (-1,-1), 6),
    ]))
    story.append(t_summary)

    story.append(PageBreak())

    # =========================================================================
    # TABLE OF CONTENTS
    # =========================================================================
    story.append(Paragraph("TABLE OF CONTENTS", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=10))

    toc_items = [
        ("SECTION 1: PROJECT OVERVIEW & MOTIVATION", "Abstract, Healthcare Context, Problem Statement, Objectives & Scope"),
        ("SECTION 2: COMPLETE FEATURE INVENTORY & VERIFICATION", "Home Dashboard, Medicine CRUD, Adherence Tracker, Reminders, Prescription Scanner, MediGuard Talk AI"),
        ("SECTION 3: COMPLETE TECHNOLOGY STACK AUDIT", "Kotlin, Android SDK, Jetpack, Room, Supabase, ML Kit, Gemini 2.5, Gradle, Architecture Components"),
        ("SECTION 4: SOFTWARE ARCHITECTURE & DESIGN PATTERNS", "MVVM Pattern, Repository Layer, Local/Remote DataSources, Data Flow, Layer Decoupling & Pattern Comparison"),
        ("SECTION 5: DATABASE DESIGN — LOCAL & CLOUD STORAGE", "Room SQLite Schema v8 (6 Entities, DAOs, Migrations) vs Supabase PostgreSQL Schemas & RLS Policies"),
        ("SECTION 6: ARTIFICIAL INTELLIGENCE, OCR & CLINICAL RAG", "Google Gemini 2.5 Flash, ML Kit OCR v16, openFDA Knowledge Retrieval, pgvector Cosine Search, Clinical Safeguards"),
        ("SECTION 7: COMPLETE APPLICATION WORKFLOWS & LIFECYCLES", "Application Startup, Auth/Session, Add Medicine, Prescription Pipeline, Talk AI, Alarm Engine, Cloud Sync, Logout"),
        ("SECTION 8: ARCHITECTURAL FLOWCHARTS & UML DIAGRAMS", "System Architecture, Activity Flowchart, Component Diagram, ER Diagram, Sequence Diagram, Alarm Hierarchy"),
        ("SECTION 9: PROJECT DIRECTORY STRUCTURE & KEY SOURCE CODE", "Codebase File Hierarchy, 15 Core Files to Master, File Communication Graph, Method Responsibilities"),
        ("SECTION 10: BUILD, INSTALLATION & RUN GUIDE", "Windows Android Studio Setup, JDK 17, Gradle Commands, Monolithic Standalone APK, Sharing & Troubleshooting"),
        ("SECTION 11: APPLICATION SECURITY, PRIVACY & PATIENT ISOLATION", "Authentication, Authorization, Row Level Security (RLS), Storage Policies, Local Encryption, Audit Logging"),
        ("SECTION 12: TESTING, VERIFICATION & QUALITY ASSURANCE", "Unit Tests, Room Memory Tests, Regression Suites, Compilation Verification, Android Test Runner Evidence"),
        ("SECTION 13: PERFORMANCE OPTIMIZATION & DESIGN DECISIONS", "Kotlin vs Java, XML vs Compose, AlarmManager vs WorkManager, Single vs Multi-Activity, Trade-Off Analysis"),
        ("SECTION 14: LIMITATIONS, VULNERABILITIES & FUTURE ROADMAP", "Honest Technical Limitations, Edge Cases, Partial Implementations, Scalability Bottlenecks, Future Scope"),
        ("SECTION 15: 100+ PROFESSOR VIVA QUESTIONS WITH MODEL ANSWERS", "Comprehensive Categorized Viva Prep: Basic, Android/Kotlin, MVVM, Database, AI/OCR, Security, Challenging"),
        ("SECTION 16: HOW TO PRESENT & DEFEND THE PROJECT", "30-Sec Pitch, 2-Min Summary, 5-Min Technical Defense, 10-Min Live Demo Script, Fallback Talking Points"),
        ("SECTION 17: ONE-PAGE LAST-MINUTE VIVA REVISION CHEAT SHEET", "Quick-Reference Formulae, Architecture Bullets, Key Numbers, Database Tables, Security Facts, Top 10 Viva Tips")
    ]

    for title, desc in toc_items:
        story.append(Paragraph(f"<b>{title}</b>", style_h3))
        story.append(Paragraph(f"<font color='#64748B'>{desc}</font>", style_callout))
        story.append(Spacer(1, 2))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 1: PROJECT OVERVIEW
    # =========================================================================
    story.append(Paragraph("SECTION 1: PROJECT OVERVIEW & MOTIVATION", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("1.1 Background & The Global Medication Adherence Crisis", style_h2))
    p1 = (
        "According to the World Health Organization (WHO), approximately 50% of patients suffering from chronic illnesses "
        "(such as hypertension, diabetes, asthma, and cardiovascular disorders) fail to take their medications as prescribed. "
        "In developing nations like India, medication non-adherence rates frequently exceed 60% due to complex multi-drug regimens, "
        "polypharmacy among elderly patients, illegible handwritten doctor prescriptions, ambiguous food timing instructions, and "
        "lack of accessible medical consultation. The clinical consequences of non-adherence are catastrophic: avoidable disease "
        "progression, preventable hospital readmissions, increased drug resistance, and billions of dollars in preventable emergency healthcare expenditures."
    )
    story.append(Paragraph(p1, style_body))

    story.append(Paragraph("1.2 Problem Statement", style_h2))
    p2 = (
        "Existing solutions in the digital health domain suffer from critical structural weaknesses:<br/>"
        "• <b>Generic Calendar Reminders:</b> Native device alarms lack clinical context (food timings, dosage strength, missed-dose guidelines, and drug interaction warnings).<br/>"
        "• <b>Cloud-Only Vulnerability:</b> Many popular health apps require a continuous internet connection. When patients travel, enter rural areas, or lose network access, reminders and schedules fail to trigger.<br/>"
        "• <b>Manual Data Entry Fatigue:</b> Entering 8 to 12 distinct medication names, milligram dosages, frequencies, and schedule times manually is tedious and highly error-prone.<br/>"
        "• <b>Lack of Intelligent Prescription Understanding:</b> Patients receive printed or handwritten doctor slips and struggle to understand medical abbreviations (e.g., '1-0-1', 'OD', 'BD', 'TDS', 'p.c.', 'a.c.').<br/>"
        "• <b>Severe Data Privacy & Role Confusion:</b> Traditional apps either fail to isolate multi-user accounts on shared mobile devices or lack administrative compliance oversight for uploaded clinical documents."
    )
    story.append(Paragraph(p2, style_body))

    story.append(Paragraph("1.3 Proposed System: MediGuard", style_h2))
    p3 = (
        "<b>MediGuard</b> is an intelligent, offline-first mobile healthcare application engineered in native Kotlin to address "
        "these systemic challenges. The application introduces a cohesive, patient-centered clinical management pipeline:<br/>"
        "1. <b>Offline-First Local Persistence:</b> Operates completely without an active internet connection using Android Room SQLite, guaranteeing that critical medication alarms fire reliably regardless of network availability.<br/>"
        "2. <b>On-Device Computer Vision (OCR):</b> Integrates Google ML Kit Text Recognition directly on the smartphone to instantly scan prescription slips, extract medication entities, and populate medication schedules automatically.<br/>"
        "3. <b>Multimodal Clinical AI (MediGuard Talk):</b> Bridges the medical communication gap by providing an empathetic, medically grounded conversational agent powered by Google Gemini 2.5 Flash and openFDA pharmaceutical knowledge retrieval.<br/>"
        "4. <b>Exact Hardware Alarms:</b> Bypasses aggressive Android battery optimizations via <code>AlarmManager.setExactAndAllowWhileIdle</code>, custom notification chimes, and interactive lockscreen dose actions (Take / Skip).<br/>"
        "5. <b>Cloud Synchronization & Cryptographic Account Isolation:</b> Employs Supabase PostgreSQL with strict Row Level Security (RLS) to synchronize records across devices while ensuring zero cross-patient data leakage."
    )
    story.append(Paragraph(p3, style_body))

    story.append(Paragraph("1.4 Project Objectives & Scope", style_h2))
    obj_table_data = [
        [Paragraph("<b>Objective</b>", style_table_header), Paragraph("<b>Implementation Strategy</b>", style_table_header), Paragraph("<b>Target Metric / Outcome</b>", style_table_header)],
        [Paragraph("Zero-Miss Medication Reminders", style_table_cell_bold), Paragraph("Android AlarmManager exact alarms with WakeLocks, ACTION_SCHEDULE_EXACT_ALARM, and boot receivers.", style_table_cell), Paragraph("100% timely delivery even during device Doze mode and across reboots.", style_table_cell)],
        [Paragraph("Automated Prescription Digitization", style_table_cell_bold), Paragraph("ML Kit on-device Latin OCR paired with regular expression heuristic clinical entity parsing.", style_table_cell), Paragraph("Eliminates >80% of manual keystrokes during medication onboarding.", style_table_cell)],
        [Paragraph("Context-Aware Clinical Q&A", style_table_cell_bold), Paragraph("Google Gemini 2.5 Flash multimodal API with RAG fallback over openFDA drug label chunks.", style_table_cell), Paragraph("Sub-2-second answers on dosage, food timing, and side effects.", style_table_cell)],
        [Paragraph("Full Offline Resilience", style_table_cell_bold), Paragraph("Room SQLite Database as Single Source of Truth; SyncWorker handles queued cloud synchronization.", style_table_cell), Paragraph("All CRUD operations, reminders, and history function without internet.", style_table_cell)],
        [Paragraph("Patient Privacy & Compliance", style_table_cell_bold), Paragraph("PostgreSQL Row Level Security (RLS), isolated storage buckets, and admin audit logging.", style_table_cell), Paragraph("Strict patient data isolation preventing unauthorized access.", style_table_cell)]
    ]
    t_obj = Table(obj_table_data, colWidths=[130, 210, 164])
    t_obj.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 5),
        ('RIGHTPADDING', (0,0), (-1,-1), 5),
    ]))
    story.append(t_obj)

    story.append(PageBreak())

    # =========================================================================
    # SECTION 2: COMPLETE FEATURE EXPLANATION
    # =========================================================================
    story.append(Paragraph("SECTION 2: COMPLETE FEATURE EXPLANATION & VERIFICATION", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("2.1 Verified Feature Inventory", style_body))
    feat_data = [
        [Paragraph("<b>Feature Name</b>", style_table_header), Paragraph("<b>Architectural Components</b>", style_table_header), Paragraph("<b>Database Tables</b>", style_table_header), Paragraph("<b>Verification Status</b>", style_table_header)],
        [
            Paragraph("<b>Home Dashboard & Adherence Summary</b>", style_table_cell_bold),
            Paragraph("<code>HomeFragment.kt</code>, <code>HomeViewModel.kt</code>, <code>MedicineAdapter.kt</code>", style_table_cell),
            Paragraph("Room: <code>medicines</code>, <code>schedules</code>, <code>dose_history</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Live UI + Room Flow", style_table_cell)
        ],
        [
            Paragraph("<b>Medicine Management (CRUD)</b>", style_table_cell_bold),
            Paragraph("<code>AddMedicineFragment.kt</code>, <code>MedicinesFragment.kt</code>, <code>MedicineRepositoryImpl.kt</code>", style_table_cell),
            Paragraph("Room & Supabase: <code>medicines</code>, <code>schedules</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Full CRUD & soft delete", style_table_cell)
        ],
        [
            Paragraph("<b>Exact Hardware Reminders</b>", style_table_cell_bold),
            Paragraph("<code>ReminderManager.kt</code>, <code>ReminderReceiver.kt</code>, <code>NotificationHelper.kt</code>", style_table_cell),
            Paragraph("Room: <code>schedules</code>, <code>medicines</code>, <code>dose_history</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Exact alarms & Doze bypass", style_table_cell)
        ],
        [
            Paragraph("<b>Prescription Scanning & OCR</b>", style_table_cell_bold),
            Paragraph("<code>PrescriptionScannerFragment.kt</code>, <code>PrescriptionParser.kt</code>, ML Kit", style_table_cell),
            Paragraph("Local cache, Room: <code>documents</code>, Supabase: <code>documents</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>On-device ML Kit OCR", style_table_cell)
        ],
        [
            Paragraph("<b>MediGuard Talk AI Chat</b>", style_table_cell_bold),
            Paragraph("<code>ChatFragment.kt</code>, <code>ChatViewModel.kt</code>, <code>MedicalRagService.kt</code>", style_table_cell),
            Paragraph("Room: <code>messages</code>, Supabase: <code>messages</code>, <code>knowledge_chunks</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Gemini 2.5 + Edge Function", style_table_cell)
        ],
        [
            Paragraph("<b>Adherence History & Calendar</b>", style_table_cell_bold),
            Paragraph("<code>HistoryFragment.kt</code>, <code>HistoryViewModel.kt</code>, <code>CalendarDayAdapter.kt</code>", style_table_cell),
            Paragraph("Room: <code>dose_history</code>, <code>medicines</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Adherence % + Day grid", style_table_cell)
        ],
        [
            Paragraph("<b>Supabase Authentication & Roles</b>", style_table_cell_bold),
            Paragraph("<code>LoginFragment.kt</code>, <code>AuthViewModel.kt</code>, <code>AuthRepositoryImpl.kt</code>", style_table_cell),
            Paragraph("Supabase Auth (GoTrue) + <code>profiles</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Email/pass + User/Admin", style_table_cell)
        ],
        [
            Paragraph("<b>Admin Inspection & Audit Logging</b>", style_table_cell_bold),
            Paragraph("<code>AdminDashboardFragment.kt</code>, <code>AdminPrescriptionsFragment.kt</code>, <code>AdminChatsFragment.kt</code>", style_table_cell),
            Paragraph("Supabase: <code>admin_audit_logs</code>, <code>documents</code>, <code>messages</code>", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Audit reason prompt + RLS", style_table_cell)
        ],
        [
            Paragraph("<b>Offline SyncWorker Engine</b>", style_table_cell_bold),
            Paragraph("<code>SyncWorker.kt</code>, <code>SyncManager.kt</code>, Android WorkManager", style_table_cell),
            Paragraph("All local Room entities with <code>syncStatus</code> flags", style_table_cell),
            Paragraph("<font color='#0D9488'><b>VERIFIED</b></font><br/>Periodic & manual sync", style_table_cell)
        ]
    ]
    t_feat = Table(feat_data, colWidths=[120, 150, 140, 94])
    t_feat.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 4),
        ('RIGHTPADDING', (0,0), (-1,-1), 4),
    ]))
    story.append(t_feat)
    story.append(Spacer(1, 8))

    story.append(Paragraph("2.2 Deep Dive: Core Clinical Features", style_h2))
    
    f1_desc = (
        "<b>1. Exact Medication Alarm & Doze-Bypass Engine:</b><br/>"
        "• <i>Problem:</i> Modern Android operating systems (API 26 through 34) enforce aggressive battery optimization "
        "(Doze Mode and App Standby). Ordinary timers, background threads, and standard WorkManager jobs are batched or postponed, "
        "causing medical reminders to trigger up to 30 to 90 minutes late — a critical clinical hazard.<br/>"
        "• <i>Implementation:</i> In <code>ReminderManager.kt</code>, MediGuard checks <code>alarmManager.canScheduleExactAlarms()</code>. "
        "It invokes <code>alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, pendingIntent)</code>. "
        "A dedicated broadcast receiver (<code>ReminderReceiver.kt</code>) acquires a temporary WakeLock, builds a high-importance "
        "notification via <code>NotificationHelper.kt</code>, rings a custom 2.2-second chime (<code>NotificationSoundManager.kt</code>), "
        "and exposes two interactive PendingIntent action buttons: <b>'Take'</b> (records dose taken in <code>dose_history</code> and schedules the next day) "
        "and <b>'Skip'</b> (records missed/skipped dose for clinical adherence calculation)."
    )
    story.append(Paragraph(f1_desc, style_body))

    f2_desc = (
        "<b>2. On-Device Prescription Extraction (OCR Pipeline):</b><br/>"
        "• <i>Problem:</i> Patients frequently misspell complex pharmaceutical names when typing on a virtual keyboard.<br/>"
        "• <i>Implementation:</i> Using Google ML Kit Text Recognition (<code>PrescriptionScannerFragment.kt</code>), MediGuard takes "
        "an image from camera or gallery, extracts all text blocks completely on-device without internet transmission, and routes the raw text "
        "through <code>PrescriptionParser.kt</code>. The parser applies regular expressions for dosages (e.g., <code>500mg</code>, <code>10ml</code>), "
        "dosage forms (e.g., <code>Tab</code>, <code>Cap</code>, <code>Syp</code>), and clinical timing patterns (e.g., <code>1-0-1</code>, <code>BD</code>, <code>after food</code>). "
        "The parsed medications are displayed in an editable review sheet (<code>PrescriptionReviewFragment.kt</code>), allowing the patient to confirm before persisting."
    )
    story.append(Paragraph(f2_desc, style_body))

    f3_desc = (
        "<b>3. MediGuard Talk: Generative Clinical Assistant & RAG:</b><br/>"
        "• <i>Problem:</i> Patients often have critical, immediate questions regarding drug indications, side effects, food interactions, and missed doses.<br/>"
        "• <i>Implementation:</i> In <code>MedicalRagService.kt</code>, when a patient submits a clinical query or attaches a prescription photo: "
        "(a) If an image or prescription context is present, it directly queries Google Gemini 2.5 Flash via multimodal REST API, passing a clinical system prompt "
        "instructing it to format structured Markdown responses with Indian brand names (e.g., Dolo 650, Augmentin, Pan 40). "
        "(b) For general queries, it contacts the Supabase Edge Function (<code>/functions/v1/medical-chat</code>), which conducts cosine vector retrieval over "
        "the <code>medical_knowledge_chunks</code> table (openFDA labels), returning grounded answers with verifiable FDA DailyMed clinical citation links."
    )
    story.append(Paragraph(f3_desc, style_body))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 3: TECHNOLOGY STACK
    # =========================================================================
    story.append(Paragraph("SECTION 3: COMPLETE TECHNOLOGY STACK AUDIT", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("3.1 Technology Evaluation & Selection Matrix", style_body))
    tech_matrix = [
        [Paragraph("<b>Technology</b>", style_table_header), Paragraph("<b>Purpose in MediGuard</b>", style_table_header), Paragraph("<b>Why Selected Over Alternatives</b>", style_table_header), Paragraph("<b>Inherent Limitations</b>", style_table_header)],
        [
            Paragraph("<b>Kotlin 1.9.22</b>", style_table_cell_bold),
            Paragraph("Primary programming language across the entire Android project.", style_table_cell),
            Paragraph("First-class null safety (eliminates NullPointerExceptions), concise data classes, and native Coroutines.", style_table_cell),
            Paragraph("Slightly larger runtime overhead than pure C++, compiler execution time.", style_table_cell)
        ],
        [
            Paragraph("<b>Android Jetpack MVVM</b>", style_table_cell_bold),
            Paragraph("Separation of UI, presentation logic, and business data.", style_table_cell),
            Paragraph("ViewModels survive Android configuration changes (screen rotations) without leaking Activities.", style_table_cell),
            Paragraph("Requires boilerplate communication patterns (LiveData/StateFlow, Repository).", style_table_cell)
        ],
        [
            Paragraph("<b>Room ORM 2.6.1 (SQLite)</b>", style_table_cell_bold),
            Paragraph("Local device database for offline-first persistence.", style_table_cell),
            Paragraph("Compile-time SQL query validation, automated schema migrations, and native Flow observation.", style_table_cell),
            Paragraph("SQLite lacks distributed concurrency; schema alterations require explicit migration scripts.", style_table_cell)
        ],
        [
            Paragraph("<b>Supabase (PostgreSQL 15+)</b>", style_table_cell_bold),
            Paragraph("Remote cloud persistence, GoTrue authentication, and file storage.", style_table_cell),
            Paragraph("Open-source Firebase alternative with enterprise SQL, pgvector extension, and Row Level Security (RLS).", style_table_cell),
            Paragraph("Requires internet connectivity for synchronization; free tier project pausing.", style_table_cell)
        ],
        [
            Paragraph("<b>Google Gemini 2.5 Flash</b>", style_table_cell_bold),
            Paragraph("Multimodal LLM for prescription analysis and clinical Q&A.", style_table_cell),
            Paragraph("State-of-the-art vision and medical reasoning at low latency (~1.5s) and cost-effective token pricing.", style_table_cell),
            Paragraph("Cloud API requiring internet connection and API key quotas; potential hallucination risks.", style_table_cell)
        ],
        [
            Paragraph("<b>Google ML Kit Text Recognition</b>", style_table_cell_bold),
            Paragraph("On-device OCR for prescription digitization.", style_table_cell),
            Paragraph("100% on-device execution (zero cloud latency, zero cost, absolute patient image privacy).", style_table_cell),
            Paragraph("Cursive or degraded doctor handwriting can result in ambiguous text recognition.", style_table_cell)
        ],
        [
            Paragraph("<b>AlarmManager (Exact Alarms)</b>", style_table_cell_bold),
            Paragraph("Scheduling hardware-exact medication reminders.", style_table_cell),
            Paragraph("Wakes device CPU from deep sleep (Doze mode) at exact minute; superior to WorkManager for alarms.", style_table_cell),
            Paragraph("Requires SCHEDULE_EXACT_ALARM permission on Android 12+ (API 31+).", style_table_cell)
        ],
        [
            Paragraph("<b>WorkManager 2.9.0</b>", style_table_cell_bold),
            Paragraph("Guaranteed deferrable background cloud synchronization.", style_table_cell),
            Paragraph("Adheres to system battery constraints, handles automatic retry backoff, and survives reboots.", style_table_cell),
            Paragraph("Not designed for exact time-critical reminder alarms; execution is batched by OS.", style_table_cell)
        ]
    ]
    t_tech = Table(tech_matrix, colWidths=[90, 130, 164, 120])
    t_tech.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 4),
        ('RIGHTPADDING', (0,0), (-1,-1), 4),
    ]))
    story.append(t_tech)
    story.append(Spacer(1, 8))

    story.append(Paragraph("3.2 Conceptual Distinction: Fundamental Computing Concepts", style_h2))
    p_disc = (
        "During a university project viva, professors frequently test foundational software engineering concepts:<br/>"
        "• <b>Programming Language vs SDK:</b> <i>Kotlin</i> is the expressive, typed programming language. The <i>Android SDK</i> (Software Development Kit) "
        "is the collection of platform APIs, compilers, and system libraries provided by Google to interact with Android hardware and lifecycle.<br/>"
        "• <b>IDE vs Build Tool:</b> <i>Android Studio</i> is the Integrated Development Environment (text editor, debugger, layout preview). "
        "<i>Gradle</i> is the standalone build automation system that compiles Kotlin, merges manifests, compresses resources, and packages the APK.<br/>"
        "• <b>Framework vs Library:</b> A <i>library</i> (e.g., ML Kit OCR, Gson) is a set of functions your code calls. A <i>framework</i> (e.g., Android Jetpack, Room) "
        "controls the execution flow and calls your code (Inversion of Control).<br/>"
        "• <b>Database vs ORM:</b> <i>SQLite</i> is the actual relational database engine embedded in Android C runtime. <i>Room</i> is an Object-Relational Mapping (ORM) "
        "library that maps Kotlin data classes directly to SQLite tables and validates SQL queries at compile time."
    )
    story.append(Paragraph(p_disc, style_body))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 4: SOFTWARE ARCHITECTURE
    # =========================================================================
    story.append(Paragraph("SECTION 4: SOFTWARE ARCHITECTURE & DESIGN PATTERNS", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("4.1 Architecture Overview: Android Jetpack MVVM + Repository Pattern", style_body))
    p_arch = (
        "MediGuard strictly adheres to the official Android architectural recommendations by implementing the "
        "<b>Model-View-ViewModel (MVVM)</b> architecture coupled with the <b>Repository Pattern</b>. "
        "This architectural separation guarantees that UI rendering, presentation logic, background persistence, "
        "and remote networking are completely decoupled into distinct, unit-testable software layers."
    )
    story.append(Paragraph(p_arch, style_body))

    arch_diagram_ascii = """
====================================================================================================
                                MEDIGUARD LAYERED ARCHITECTURE
====================================================================================================

 [ UI LAYER ]                 Fragments & Activities (XML Layouts, ViewBinding)
                              HomeFragment | MedicinesFragment | ChatFragment | AdminDashboard
                                     │                            ▲
                                     │ User Actions               │ LiveData / StateFlow Observation
                                     ▼                            │
 [ PRESENTATION LAYER ]       ViewModels (Lifecycle-Aware State Holders)
                              HomeViewModel | MedicineViewModel | ChatViewModel | AuthViewModel
                                     │                            ▲
                                     │ Dispatches Suspend Calls   │ Exposes Kotlin Coroutine Flows
                                     ▼                            │
 [ REPOSITORY LAYER ]         Repository Interfaces & Implementations (Single Source of Truth)
                              MedicineRepositoryImpl | DocumentRepositoryImpl | AdminRepositoryImpl
                                     │                                            │
               ┌─────────────────────┴──────────────────────┐                     │
               ▼                                            ▼                     │
 [ LOCAL DATA SOURCE ]                            [ REMOTE DATA SOURCE ]          │
 Room Database (SQLite v8)                        Supabase Cloud Client           │
 DAO Interfaces (MedicineDao, ScheduleDao)        PostgREST | GoTrue Auth | Bucket│
       │                                                    │                     │
       ▼                                                    ▼                     ▼
 Physical SQLite File (.db)                       PostgreSQL Cloud Database   [ WorkManager ]
 on Android Device Internal Storage               with Row Level Security     SyncWorker.kt
====================================================================================================
    """
    story.append(make_code_box(arch_diagram_ascii))
    story.append(Paragraph("<i>Figure 4.1: MediGuard System Architecture & Directional Data Flow</i>", style_callout))
    story.append(Spacer(1, 8))

    story.append(Paragraph("4.2 Responsibilities of Architectural Layers", style_h2))
    layers_data = [
        [Paragraph("<b>Layer</b>", style_table_header), Paragraph("<b>Concrete MediGuard Class</b>", style_table_header), Paragraph("<b>Core Architectural Responsibilities</b>", style_table_header)],
        [
            Paragraph("<b>View (UI Layer)</b>", style_table_cell_bold),
            Paragraph("<code>HomeFragment.kt</code><br/><code>fragment_home.xml</code>", style_table_cell),
            Paragraph("Renders widgets on screen, captures button clicks and touch gestures, observes ViewModel StateFlows, and displays Toast/Dialog alerts. Contains <b>zero business logic</b>.", style_table_cell)
        ],
        [
            Paragraph("<b>ViewModel Layer</b>", style_table_cell_bold),
            Paragraph("<code>HomeViewModel.kt</code><br/><code>MedicineViewModel.kt</code>", style_table_cell),
            Paragraph("Survives screen rotations, encapsulates presentation state, coordinates asynchronous Coroutine coroutineScope launches, and dispatches domain calls to Repositories.", style_table_cell)
        ],
        [
            Paragraph("<b>Repository Layer</b>", style_table_cell_bold),
            Paragraph("<code>MedicineRepository.kt</code><br/><code>MedicineRepositoryImpl.kt</code>", style_table_cell),
            Paragraph("Acts as the <b>Single Source of Truth (SSOT)</b>. Decides whether to query local Room DAOs or remote Supabase REST endpoints. Manages syncStatus flags.", style_table_cell)
        ],
        [
            Paragraph("<b>Local Data Source</b>", style_table_cell_bold),
            Paragraph("<code>AppDatabase.kt</code><br/><code>MedicineDao.kt</code>", style_table_cell),
            Paragraph("Executes compile-time verified SQLite queries, performs database migrations, and exposes real-time reactive <code>Flow&lt;List&lt;Entity&gt;&gt;</code> streams directly to repositories.", style_table_cell)
        ],
        [
            Paragraph("<b>Remote Data Source</b>", style_table_cell_bold),
            Paragraph("<code>SupabaseService.kt</code><br/><code>MedicalRagService.kt</code>", style_table_cell),
            Paragraph("Communicates with remote Supabase PostgreSQL endpoints over HTTPS via Ktor client. Passes Bearer JWT auth tokens and serializes JSON DTOs.", style_table_cell)
        ]
    ]
    t_layers = Table(layers_data, colWidths=[100, 140, 264])
    t_layers.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 5),
        ('RIGHTPADDING', (0,0), (-1,-1), 5),
    ]))
    story.append(t_layers)
    story.append(Spacer(1, 8))

    story.append(Paragraph("4.3 Architectural Comparison: Why MVVM is Superior to MVC and MVP", style_h2))
    p_comp = (
        "In university vivas, examiners routinely ask: <i>'Why did you select MVVM instead of MVC or MVP?'</i><br/>"
        "• <b>Classic MVC (Model-View-Controller):</b> In Android, the Activity or Fragment serves as both View and Controller. "
        "This leads to the dreaded <i>'God Activity'</i> anti-pattern where a single 2000-line class handles UI, networking, and database logic, "
        "making automated unit testing virtually impossible.<br/>"
        "• <b>MVP (Model-View-Presenter):</b> The Presenter holds a direct reference to the View interface. However, because Presenter "
        "and View are tightly coupled 1-to-1, screen rotations recreate the View and cause memory leaks or NullPointerExceptions unless manually managed.<br/>"
        "• <b>MVVM (Model-View-ViewModel):</b> The ViewModel has <b>zero reference</b> to the View (Android Activity/Fragment). "
        "Instead, the View observes observable data streams (<code>StateFlow</code> or <code>LiveData</code>). The ViewModel survives configuration changes, "
        "and presentation logic can be thoroughly tested using JUnit without needing Android emulator devices."
    )
    story.append(Paragraph(p_comp, style_body))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 5: DATABASE DESIGN
    # =========================================================================
    story.append(Paragraph("SECTION 5: DATABASE DESIGN — LOCAL & CLOUD STORAGE", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("5.1 Local Database Architecture: Android Room (SQLite)", style_h2))
    p_room = (
        "MediGuard implements an offline-first storage strategy managed by <b>Room Database Version 8</b> (<code>AppDatabase.kt</code>). "
        "Room operates on an embedded SQLite database stored inside the application's private sandboxed directory: "
        "<code>/data/data/com.mediguard.app/databases/mediguard.db</code>. The schema encompasses 6 distinct relational entities:"
    )
    story.append(Paragraph(p_room, style_body))

    room_entities = [
        [Paragraph("<b>Entity / Table</b>", style_table_header), Paragraph("<b>Primary Key</b>", style_table_header), Paragraph("<b>Foreign Keys & Constraints</b>", style_table_header), Paragraph("<b>Purpose in MediGuard</b>", style_table_header)],
        [
            Paragraph("<b>UserEntity</b><br/><code>users</code>", style_table_cell_bold),
            Paragraph("<code>id: String</code> (UUID)", style_table_cell),
            Paragraph("Unique email constraint", style_table_cell),
            Paragraph("Stores local authenticated patient profile, email, gender, phone, blood group, and language.", style_table_cell)
        ],
        [
            Paragraph("<b>MedicineEntity</b><br/><code>medicines</code>", style_table_cell_bold),
            Paragraph("<code>id: String</code> (UUID)", style_table_cell),
            Paragraph("Indexed on <code>userId</code>, soft-delete <code>deletedAt</code>", style_table_cell),
            Paragraph("Core medication entity: name, strength, dose, unit, frequency, instructions, syncStatus.", style_table_cell)
        ],
        [
            Paragraph("<b>ScheduleEntity</b><br/><code>schedules</code>", style_table_cell_bold),
            Paragraph("<code>id: String</code> (UUID)", style_table_cell),
            Paragraph("FK to <code>medicines(id)</code> ON DELETE CASCADE", style_table_cell),
            Paragraph("Daily reminder times (e.g. '08:00 AM', '08:00 PM') used by ReminderManager.", style_table_cell)
        ],
        [
            Paragraph("<b>DoseHistoryEntity</b><br/><code>dose_history</code>", style_table_cell_bold),
            Paragraph("<code>id: Long</code> (AutoInc)", style_table_cell),
            Paragraph("FK to <code>medicines(id)</code>, FK to <code>schedules(id)</code>", style_table_cell),
            Paragraph("Audit log of dose events: scheduledTimeMs, actualActionTimeMs, status ('TAKEN', 'MISSED', 'SKIPPED').", style_table_cell)
        ],
        [
            Paragraph("<b>DocumentEntity</b><br/><code>documents</code>", style_table_cell_bold),
            Paragraph("<code>id: String</code> (UUID)", style_table_cell),
            Paragraph("Indexed on <code>userId</code>", style_table_cell),
            Paragraph("Metadata of scanned prescriptions: fileName, mimeType, objectPath (Supabase Storage path), syncStatus.", style_table_cell)
        ],
        [
            Paragraph("<b>MessageEntity</b><br/><code>messages</code>", style_table_cell_bold),
            Paragraph("<code>id: String</code> (UUID)", style_table_cell),
            Paragraph("Indexed on <code>userId</code>, ordered by <code>createdAt</code>", style_table_cell),
            Paragraph("Chat dialogue between patient and MediGuard Talk AI: content, isFromUser, timestamp, syncStatus.", style_table_cell)
        ]
    ]
    t_room = Table(room_entities, colWidths=[110, 90, 140, 164])
    t_room.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 4),
        ('RIGHTPADDING', (0,0), (-1,-1), 4),
    ]))
    story.append(t_room)
    story.append(Spacer(1, 8))

    story.append(Paragraph("5.2 Remote Database Architecture: Supabase (PostgreSQL 15+)", style_h2))
    p_supa = (
        "The remote backend is powered by <b>Supabase PostgreSQL</b>. Unlike typical unsecured REST backends, "
        "Supabase enforces security at the database engine level through <b>Row Level Security (RLS)</b> policies. "
        "Every incoming SQL query executed by the mobile client is evaluated against the authenticated user's JWT token (<code>auth.uid()</code>).<br/>"
        "• <b>profiles:</b> Mirrors GoTrue auth users; stores <code>role</code> ('USER' or 'ADMIN').<br/>"
        "• <b>medicines & medicine_schedules:</b> Cloud mirror of patient medications and schedules.<br/>"
        "• <b>dose_history:</b> Historical log used for cross-device adherence synchronization.<br/>"
        "• <b>documents:</b> Prescription metadata tracking storage object paths in the <code>prescriptions</code> bucket.<br/>"
        "• <b>admin_audit_logs:</b> Tamper-evident administrative audit log tracking when an admin views patient prescriptions or chat logs.<br/>"
        "• <b>medical_knowledge_chunks:</b> pgvector table holding 1536-dimensional embeddings of openFDA drug literature."
    )
    story.append(Paragraph(p_supa, style_body))

    story.append(Paragraph("5.3 Comparison: Local Room SQLite vs Remote Supabase PostgreSQL", style_h2))
    db_comp = [
        [Paragraph("<b>Comparison Metric</b>", style_table_header), Paragraph("<b>Local Room (SQLite)</b>", style_table_header), Paragraph("<b>Remote Supabase (PostgreSQL)</b>", style_table_header)],
        [Paragraph("Physical Location", style_table_cell_bold), Paragraph("On-device flash storage (/data/data/com.mediguard.app)", style_table_cell), Paragraph("Hosted cloud server (Supabase AWS / PostgreSQL engine)", style_table_cell)],
        [Paragraph("Network Dependency", style_table_cell_bold), Paragraph("100% Offline (Zero internet latency, zero packet loss)", style_table_cell), Paragraph("Requires active internet connection (Wi-Fi or Mobile Data)", style_table_cell)],
        [Paragraph("Access Control", style_table_cell_bold), Paragraph("Sandboxed by Android OS user-space permissions", style_table_cell), Paragraph("Enforced by PostgreSQL Row Level Security (RLS) policies", style_table_cell)],
        [Paragraph("Multi-Device Sync", style_table_cell_bold), Paragraph("Isolated to single smartphone device", style_table_cell), Paragraph("Universal state synced across all authorized patient devices", style_table_cell)],
        [Paragraph("Vector / AI Search", style_table_cell_bold), Paragraph("Heuristic regex and text search", style_table_cell), Paragraph("pgvector HNSW index for cosine similarity embeddings", style_table_cell)]
    ]
    t_db_comp = Table(db_comp, colWidths=[120, 192, 192])
    t_db_comp.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 5),
        ('RIGHTPADDING', (0,0), (-1,-1), 5),
    ]))
    story.append(t_db_comp)

    story.append(PageBreak())

    # =========================================================================
    # SECTION 6: AI MODELS AND INTELLIGENT FEATURES
    # =========================================================================
    story.append(Paragraph("SECTION 6: ARTIFICIAL INTELLIGENCE, OCR & CLINICAL RAG", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("6.1 Exhaustive AI & Machine Learning Component Inventory", style_body))
    ai_inventory = [
        [Paragraph("<b>Component / Model</b>", style_table_header), Paragraph("<b>Provider / Type</b>", style_table_header), Paragraph("<b>Execution Realm</b>", style_table_header), Paragraph("<b>Input & Output Data</b>", style_table_header)],
        [
            Paragraph("<b>Google Gemini 2.5 Flash</b><br/>(<code>gemini-2.5-flash</code>)", style_table_cell_bold),
            Paragraph("Google DeepMind<br/>Multimodal Generative LLM", style_table_cell),
            Paragraph("Cloud API (HTTPS REST)<br/>Endpoint: generativelanguage.googleapis.com", style_table_cell),
            Paragraph("<b>Input:</b> Clinical prompt, user query, optional Base64 prescription image.<br/><b>Output:</b> Structured Markdown with food timing, side effects, precautions, Indian brands.", style_table_cell)
        ],
        [
            Paragraph("<b>Google Gemini 2.5 Flash-Lite</b><br/>(<code>gemini-2.5-flash-lite</code>)", style_table_cell_bold),
            Paragraph("Google DeepMind<br/>Low-latency Fallback LLM", style_table_cell),
            Paragraph("Cloud API (HTTPS REST)<br/>Automatic failover in MedicalRagService", style_table_cell),
            Paragraph("<b>Input:</b> Same text prompt if primary model encounters HTTP 429/500.<br/><b>Output:</b> Concise, high-speed clinical guidance.", style_table_cell)
        ],
        [
            Paragraph("<b>Google ML Kit Text Recognition</b><br/>(v16.0.0)", style_table_cell_bold),
            Paragraph("Google ML Kit<br/>On-Device Computer Vision (OCR)", style_table_cell),
            Paragraph("100% On-Device (Native C++ / NPU)<br/>Library: <code>libmlkit_google_ocr_pipeline.so</code>", style_table_cell),
            Paragraph("<b>Input:</b> Bitmap / JPEG prescription or lab report photo.<br/><b>Output:</b> Raw text lines, bounding boxes, character coordinates.", style_table_cell)
        ],
        [
            Paragraph("<b>Gemini Embeddings</b><br/>(<code>gemini-embedding-001</code>)", style_table_cell_bold),
            Paragraph("Google AI / Supabase<br/>Vector Embedding Model", style_table_cell),
            Paragraph("Cloud Database Extension<br/>PostgreSQL <code>pgvector</code> extension", style_table_cell),
            Paragraph("<b>Input:</b> openFDA clinical drug label chunks.<br/><b>Output:</b> 1536-dimensional vector stored in <code>medical_knowledge_chunks</code> table.", style_table_cell)
        ],
        [
            Paragraph("<b>Medical RAG Edge Pipeline</b><br/>(<code>/functions/v1/medical-chat</code>)", style_table_cell_bold),
            Paragraph("Supabase Edge Functions<br/>Deno TypeScript Runtime", style_table_cell),
            Paragraph("Cloud Edge Serverless Function<br/>Executed geographically close to user", style_table_cell),
            Paragraph("<b>Input:</b> User clinical query.<br/><b>Output:</b> Grounded answer + authoritative FDA DailyMed citation URLs.", style_table_cell)
        ]
    ]
    t_ai = Table(ai_inventory, colWidths=[120, 110, 120, 154])
    t_ai.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 4),
        ('RIGHTPADDING', (0,0), (-1,-1), 4),
    ]))
    story.append(t_ai)
    story.append(Spacer(1, 8))

    story.append(Paragraph("6.2 What is Retrieval-Augmented Generation (RAG) and Why is it Essential in Medicine?", style_h2))
    p_rag = (
        "During a viva, professors scrutinize AI claims intensely: <i>'Why did you use RAG instead of just prompting an LLM?'</i><br/>"
        "• <b>The Hallucination Danger:</b> Standard Large Language Models (LLMs) are probabilistic next-token predictors. "
        "In healthcare, an LLM might generate plausible-sounding but factually lethal dosage instructions (e.g., confusing 5mg with 50mg of Warfarin).<br/>"
        "• <b>The RAG Solution:</b> In <b>Retrieval-Augmented Generation (RAG)</b>, the LLM is not allowed to generate medical facts from its raw memory alone. "
        "Instead, the system first retrieves verified, authoritative literature chunks from the <b>openFDA pharmaceutical database</b> using cosine "
        "similarity search (<code>match_medical_knowledge</code> RPC). These verified chunks are injected directly into the LLM prompt as ground truth.<br/>"
        "• <b>Clinical Guardrails:</b> As implemented in <code>MedicalRagService.kt</code>: (1) System prompt mandates strict adherence to verified evidence; "
        "(2) Temperature is set to a low <b>0.4</b> to enforce deterministic factual accuracy; (3) If evidence is insufficient, the system explicitly disclaims certainty; "
        "(4) Every answer appends clickable reference links to official FDA DailyMed documentation."
    )
    story.append(Paragraph(p_rag, style_body))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 7: COMPLETE APPLICATION WORKFLOWS
    # =========================================================================
    story.append(Paragraph("SECTION 7: COMPLETE APPLICATION WORKFLOWS & LIFECYCLES", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    workflows = [
        ("Workflow A: Cold App Launch & Session Restoration", 
         "1. User taps MediGuard icon on launcher.\n"
         "2. Application class (MediGuardApplication.kt) executes onCreate(): initializes Supabase client, configures Notification Channels (NotificationHelper.kt), and applies ThemePreferences (defaulting strictly to Light Mode).\n"
         "3. MainActivity.kt launches with Splash Theme, instantiates NavController with nav_graph.xml.\n"
         "4. AuthViewModel evaluates local session: if GoTrue session token exists and is valid, queries profiles table to verify user role ('USER' vs 'ADMIN').\n"
         "5. Navigates directly to HomeFragment (if patient) or AdminDashboardFragment (if admin). If unauthenticated, navigates to LoginFragment."),

        ("Workflow B: Medication Addition & Reminder Scheduling Pipeline",
         "1. User taps 'Add Medicine' (+ FAB) on HomeFragment.\n"
         "2. AddMedicineFragment.kt captures name, strength, unit, dosage form, frequency (OD, BD, TDS), and reminder times.\n"
         "3. On 'Save Medicine' click, MedicineViewModel dispatches insert to MedicineRepositoryImpl.\n"
         "4. Repository saves MedicineEntity and ScheduleEntity records into local Room SQLite database with syncStatus = 'PENDING_INSERT'.\n"
         "5. ReminderManager.scheduleMedicineReminders() is invoked immediately: queries AlarmManager.setExactAndAllowWhileIdle() for each scheduled time.\n"
         "6. SyncWorker is enqueued via WorkManager to push the new records to Supabase in the background whenever network is reachable."),

        ("Workflow C: Exact Alarm Firing & Lockscreen Dose Action Execution",
         "1. AlarmManager hardware RTC alarm fires at the exact scheduled minute.\n"
         "2. Android OS awakens device CPU and dispatches broadcast intent to ReminderReceiver.kt.\n"
         "3. ReminderReceiver acquires temporary WakeLock, loads medicine details, and triggers NotificationHelper.showReminderNotification().\n"
         "4. A high-priority heads-up notification appears with custom sound chime (NotificationSoundManager.kt) and action buttons: 'Take' and 'Skip'.\n"
         "5. If user taps 'Take': ReminderReceiver logs a DoseHistoryEntity ('TAKEN') in Room, updates adherence score, and reschedules the alarm for tomorrow.\n"
         "6. If user taps 'Skip': ReminderReceiver logs a DoseHistoryEntity ('SKIPPED'), dismisses notification, and reschedules for tomorrow."),

        ("Workflow D: Prescription OCR Scanning Pipeline",
         "1. User opens PrescriptionScannerFragment.kt and captures or uploads a prescription slip photo.\n"
         "2. Image is converted to InputImage and passed to Google ML Kit TextRecognizer.process().\n"
         "3. ML Kit returns structured Text blocks completely on-device without cloud transmission.\n"
         "4. PrescriptionParser.kt parses lines using clinical regular expressions to extract medicine name, strength, dosage form, and frequency.\n"
         "5. Extracted medicines are displayed in PrescriptionReviewFragment.kt for user confirmation.\n"
         "6. Confirmed medicines are saved into Room database, and the image is queued for upload to Supabase Storage bucket 'prescriptions'."),

        ("Workflow E: MediGuard Talk Multimodal AI Chat",
         "1. User types a medical question or attaches a prescription photo in ChatFragment.kt.\n"
         "2. ChatViewModel inserts message into Room MessageEntity with isFromUser = true.\n"
         "3. MedicalRagService.queryMedicalChat() is invoked: queries Google Gemini 2.5 Flash API directly using low-temperature clinical instructions.\n"
         "4. Gemini returns structured medical explanation (indications, food timing, side effects, precautions, common Indian brand equivalents).\n"
         "5. ChatViewModel persists AI response into Room MessageEntity and updates UI via StateFlow.\n"
         "6. SyncWorker synchronizes message history to Supabase messages table in background."),

        ("Workflow F: Secure Multi-User Logout & Account Isolation",
         "1. User taps 'Logout' in MoreFragment.kt.\n"
         "2. MaterialAlertDialogBuilder prompts user for confirmation.\n"
         "3. On confirmation: (a) Supabase GoTrue session is revoked remotely; (b) AuthToken and user preferences are cleared from EncryptedSharedPreferences; "
         "(c) All active AlarmManager alarms are cancelled via ReminderManager; (d) In-memory ViewModels are cleared; "
         "(e) NavController pops backstack and routes to LoginFragment.\n"
         "4. Guarantees that subsequent users logging into the same physical smartphone see zero cached data from previous users.")
    ]

    for title, steps in workflows:
        story.append(Paragraph(f"<b>{title}</b>", style_h2))
        story.append(Paragraph(steps.replace("\n", "<br/>"), style_body))
        story.append(Spacer(1, 3))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 8: FLOWCHARTS AND ARCHITECTURAL DIAGRAMS
    # =========================================================================
    story.append(Paragraph("SECTION 8: ARCHITECTURAL FLOWCHARTS & UML DIAGRAMS", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    diag1 = """
[ USER ACTION: ADD MEDICINE ]
             │
             ▼
[ AddMedicineFragment ] ──── Form Validation (Name, Dosage, Time)
             │
             ▼
[ MedicineViewModel ] ────── Dispatches Coroutine viewModelScope.launch(Dispatchers.IO)
             │
             ▼
[ MedicineRepositoryImpl ] ─ Single Source of Truth Coordinator
             │
      ┌──────┴──────────────────────────────────┐
      ▼                                         ▼
[ Room DAO: MedicineDao ]             [ SyncWorker (WorkManager) ]
      │                                         │
      ▼                                         ▼
[ SQLite DB: /data/data/... ]          [ Supabase HTTPS POST ]
Inserts MedicineEntity & ScheduleEntity  Inserts into public.medicines
syncStatus = 'PENDING_INSERT'          Updates syncStatus = 'SYNCED'
      │
      ▼
[ ReminderManager.kt ]
Calculates Trigger Time in Epoch Milliseconds
Invokes AlarmManager.setExactAndAllowWhileIdle(RTC_WAKEUP, triggerMs, pendingIntent)
    """
    story.append(Paragraph("8.1 Add Medicine & Reminder Flowchart", style_h2))
    story.append(make_code_box(diag1))
    story.append(Paragraph("<i>Figure 8.1: End-to-End Add Medicine Persistence and Alarm Execution Flowchart</i>", style_callout))
    story.append(Spacer(1, 8))

    diag2 = """
+-----------------------------------------------------------------------------------------+
|                                    ROOM SQLite SCHEMA v8                                |
+-----------------------------------------------------------------------------------------+
|  users                                   medicines                                      |
|  -------------------------               -------------------------                      |
|  PK  id: TEXT (UUID)                     PK  id: TEXT (UUID)                            |
|      fullName: TEXT                          userId: TEXT                               |
|      email: TEXT (UNIQUE)                    name: TEXT                                 |
|      phone: TEXT                             strength: TEXT                             |
|      gender: TEXT                            frequency: TEXT                            |
|      bloodGroup: TEXT                        syncStatus: TEXT                           |
|      syncStatus: TEXT                        deletedAt: INTEGER                         |
|                                                      │                                  |
|                                                      │ 1:N (ON DELETE CASCADE)          |
|                                                      ▼                                  |
|  documents                               schedules                                      |
|  -------------------------               -------------------------                      |
|  PK  id: TEXT (UUID)                     PK  id: TEXT (UUID)                            |
|      userId: TEXT                            medicineId: TEXT (FK)                      |
|      fileName: TEXT                          timeOfDay: TEXT ('08:00 AM')               |
|      objectPath: TEXT                        syncStatus: TEXT                           |
|      syncStatus: TEXT                                │                                  |
|                                                      │ 1:N                              |
|  messages                                            ▼                                  |
|  -------------------------               dose_history                                   |
|  PK  id: TEXT (UUID)                     -------------------------                      |
|      userId: TEXT                        PK  id: INTEGER (AutoInc)                      |
|      content: TEXT                           medicineId: TEXT (FK)                      |
|      isFromUser: INTEGER                     scheduleId: TEXT (FK)                      |
|      syncStatus: TEXT                        scheduledTimeMs: INTEGER                   |
|                                              status: TEXT ('TAKEN', 'SKIPPED')          |
+-----------------------------------------------------------------------------------------+
    """
    story.append(Paragraph("8.2 Entity-Relationship (ER) Diagram", style_h2))
    story.append(make_code_box(diag2))
    story.append(Paragraph("<i>Figure 8.2: Local Room SQLite Relational Database Entity-Relationship Diagram</i>", style_callout))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 9: PROJECT DIRECTORY STRUCTURE & KEY SOURCE CODE
    # =========================================================================
    story.append(Paragraph("SECTION 9: PROJECT DIRECTORY STRUCTURE & KEY SOURCE CODE", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("9.1 Project Directory Tree Hierarchy", style_body))
    dir_tree = """
MediGuard_MAD/
├── app/
│   ├── src/main/
│   │   ├── java/com/mediguard/app/
│   │   │   ├── data/
│   │   │   │   ├── local/
│   │   │   │   │   ├── AppDatabase.kt          <- Room Database definition (v8) & migrations
│   │   │   │   │   ├── dao/                    <- MedicineDao, ScheduleDao, UserDao, etc.
│   │   │   │   │   └── entity/                 <- MedicineEntity, ScheduleEntity, etc.
│   │   │   │   ├── remote/                     <- SupabaseService.kt, MedicalRagService.kt
│   │   │   │   ├── repository/                 <- MedicineRepositoryImpl.kt, AdminRepoImpl.kt
│   │   │   │   └── sync/                       <- SyncWorker.kt, SyncManager.kt
│   │   │   ├── notifications/                  <- ReminderManager.kt, ReminderReceiver.kt
│   │   │   ├── ui/
│   │   │   │   ├── admin/                      <- AdminDashboard, AdminPrescriptions, Chats
│   │   │   │   ├── auth/                       <- LoginFragment, RegisterFragment, AuthViewModel
│   │   │   │   ├── chat/                       <- ChatFragment, ChatViewModel
│   │   │   │   ├── history/                    <- HistoryFragment, HistoryViewModel
│   │   │   │   ├── home/                       <- HomeFragment, HomeViewModel
│   │   │   │   ├── medicine/                   <- AddMedicineFragment, PrescriptionScanner
│   │   │   │   └── more/                       <- MoreFragment (Grouped settings, APK share)
│   │   │   └── util/                           <- PrescriptionParser.kt, ThemePreferences.kt
│   │   ├── res/                                <- XML Layouts, Drawables, Values, Colors
│   │   └── AndroidManifest.xml                 <- Manifest permissions, services, receivers
│   └── build.gradle.kts                        <- App-level dependencies, SDK config (34)
├── supabase/migrations/                        <- 13 production SQL migrations & RLS policies
├── build.gradle.kts                            <- Root build configuration
└── gradle.properties                           <- JVM args, android.buildOnlyTargetAbi=false
    """
    story.append(make_code_box(dir_tree))
    story.append(Spacer(1, 8))

    story.append(Paragraph("9.2 Top 15 Essential Source Files Every Student Must Study for Viva", style_h2))
    files_matrix = [
        [Paragraph("<b>File Name & Path</b>", style_table_header), Paragraph("<b>Architectural Role</b>", style_table_header), Paragraph("<b>Why It Matters for the Viva</b>", style_table_header)],
        [Paragraph("<code>AppDatabase.kt</code>", style_table_cell_bold), Paragraph("Room Database v8", style_table_cell), Paragraph("Shows database schema, 6 entities, and automated migration scripts (Migration 3->4, 4->5).", style_table_cell)],
        [Paragraph("<code>MedicineRepositoryImpl.kt</code>", style_table_cell_bold), Paragraph("Repository Layer", style_table_cell), Paragraph("Core Single Source of Truth: coordinates Room SQLite insertions, syncStatus, and WorkManager.", style_table_cell)],
        [Paragraph("<code>ReminderManager.kt</code>", style_table_cell_bold), Paragraph("Hardware Alarms", style_table_cell), Paragraph("Demonstrates exact RTC alarm scheduling, Doze Mode bypass, and time parsing.", style_table_cell)],
        [Paragraph("<code>ReminderReceiver.kt</code>", style_table_cell_bold), Paragraph("Broadcast Receiver", style_table_cell), Paragraph("Handles hardware alarm wakeups, triggers notifications, and processes 'Take'/'Skip' dose actions.", style_table_cell)],
        [Paragraph("<code>MedicalRagService.kt</code>", style_table_cell_bold), Paragraph("AI & RAG Client", style_table_cell), Paragraph("Direct REST queries to Google Gemini 2.5 Flash, low temperature, and Supabase RAG fallback.", style_table_cell)],
        [Paragraph("<code>PrescriptionParser.kt</code>", style_table_cell_bold), Paragraph("Clinical Regex Parser", style_table_cell), Paragraph("Parses raw OCR text into medicine dosage, strength, form, and frequency entities.", style_table_cell)],
        [Paragraph("<code>HomeViewModel.kt</code>", style_table_cell_bold), Paragraph("Presentation Layer", style_table_cell), Paragraph("Observes Room reactive Flow streams, calculates daily adherence, and manages UI state.", style_table_cell)],
        [Paragraph("<code>SyncWorker.kt</code>", style_table_cell_bold), Paragraph("Background Sync", style_table_cell), Paragraph("WorkManager CoroutineWorker: batches and pushes pending Room records to Supabase.", style_table_cell)],
        [Paragraph("<code>AdminRepositoryImpl.kt</code>", style_table_cell_bold), Paragraph("Admin & Security", style_table_cell), Paragraph("Demonstrates role verification (is_admin), prescription retrieval, and mandatory audit logging.", style_table_cell)],
        [Paragraph("<code>ThemePreferences.kt</code>", style_table_cell_bold), Paragraph("Theme Utility", style_table_cell), Paragraph("Enforces Light Mode default for new users and coordinates NightMode switching.", style_table_cell)],
        [Paragraph("<code>MoreFragment.kt</code>", style_table_cell_bold), Paragraph("UI / App Settings", style_table_cell), Paragraph("Implements grouped category cards, accessibility settings, and standalone APK sharing.", style_table_cell)],
        [Paragraph("<code>AndroidManifest.xml</code>", style_table_cell_bold), Paragraph("Application Manifest", style_table_cell), Paragraph("Declares permissions (SCHEDULE_EXACT_ALARM, CAMERA), receivers, and removes testOnly.", style_table_cell)],
        [Paragraph("<code>build.gradle.kts</code>", style_table_cell_bold), Paragraph("Build Configuration", style_table_cell), Paragraph("Configures compileSdk 34, minSdk 26, NDK ABI filters, and Supabase/ML Kit dependencies.", style_table_cell)],
        [Paragraph("<code>10_medical_knowledge_rag.sql</code>", style_table_cell_bold), Paragraph("Supabase SQL", style_table_cell), Paragraph("Enables pgvector, HNSW index, and match_medical_knowledge similarity search RPC.", style_table_cell)],
        [Paragraph("<code>12_admin_prescriptions_and_chats.sql</code>", style_table_cell_bold), Paragraph("Supabase Security", style_table_cell), Paragraph("Establishes RLS policies for admin document viewing and audit trail immutability.", style_table_cell)]
    ]
    t_files = Table(files_matrix, colWidths=[130, 110, 264])
    t_files.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3),
        ('LEFTPADDING', (0,0), (-1,-1), 4),
        ('RIGHTPADDING', (0,0), (-1,-1), 4),
    ]))
    story.append(t_files)

    story.append(PageBreak())

    # =========================================================================
    # SECTION 10: HOW TO RUN THE PROJECT
    # =========================================================================
    story.append(Paragraph("SECTION 10: BUILD, INSTALLATION & RUN GUIDE", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("10.1 Environment Prerequisites (Windows 10/11)", style_h2))
    p_run = (
        "• <b>Java Development Kit (JDK):</b> OpenJDK 17 or Oracle JDK 17 (Gradle 8.7 requires Java 17).<br/>"
        "• <b>Android Studio:</b> Android Studio Iguana (2023.2.1), Jellyfish (2024.1.1), or Ladybug.<br/>"
        "• <b>Android SDK Platform:</b> Android API 34 (compileSdk) and API 26 (minSdk).<br/>"
        "• <b>Android Device / Emulator:</b> Physical Android phone with USB Debugging enabled, or Android Virtual Device (AVD) running API 30+."
    )
    story.append(Paragraph(p_run, style_body))

    story.append(Paragraph("10.2 Step-by-Step Build & Run Execution", style_h2))
    p_steps = (
        "1. <b>Clone or Open:</b> Open Android Studio $\to$ <code>File $\to$ Open...</code> $\to$ Select <code>D:\\PROGRAM\\PROJECT\\Mad_project\\MediGuard_MAD</code>.<br/>"
        "2. <b>Gradle Sync:</b> Wait for Android Studio to index files and complete Gradle sync.<br/>"
        "3. <b>Build Command Line Test:</b> Open Terminal inside the project folder and execute:<br/>"
        "   <code>.\\gradlew.bat testDebugUnitTest</code> (Executes all 22 JUnit regression unit test suites; confirms compilation and logic).<br/>"
        "4. <b>Assemble Universal Standalone APK:</b> Execute:<br/>"
        "   <code>.\\gradlew.bat assembleDebug</code><br/>"
        "   This generates the universal <b>54.2 MB</b> standalone APK at: <code>app\\build\\outputs\\apk\\debug\\app-debug.apk</code>.<br/>"
        "5. <b>Deploy to Phone:</b> Click the green <b>Run</b> button in Android Studio, or execute: <code>adb install -r app\\build\\outputs\\apk\\debug\\app-debug.apk</code>."
    )
    story.append(Paragraph(p_steps, style_body))

    story.append(Paragraph("10.3 Troubleshooting Common Viva & Demonstration Issues", style_h2))
    trouble_data = [
        [Paragraph("<b>Observed Problem</b>", style_table_header), Paragraph("<b>Underlying Root Cause</b>", style_table_header), Paragraph("<b>Immediate Demonstration Solution</b>", style_table_header)],
        [
            Paragraph("<b>'App not installed as package appears to be invalid'</b>", style_table_cell_bold),
            Paragraph("APK was compiled with <code>android:testOnly='true'</code> which blocks non-ADB installs.", style_table_cell),
            Paragraph("Verify <code>android.injected.testOnly=false</code> in <code>gradle.properties</code> and <code>tools:remove='android:testOnly'</code> in Manifest. Use <code>app-debug.apk</code>.", style_table_cell)
        ],
        [
            Paragraph("<b>Shared APK is 26 MB instead of 54 MB</b>", style_table_cell_bold),
            Paragraph("Android Studio deployment injected single-ABI filter (<code>arm64-v8a</code>) for speed.", style_table_cell),
            Paragraph("Added <code>android.buildOnlyTargetAbi=false</code> in <code>gradle.properties</code> to force all 4 architectures into build.", style_table_cell)
        ],
        [
            Paragraph("<b>Reminder notification does not pop up</b>", style_table_cell_bold),
            Paragraph("Exact alarm permission not granted or notification channel disabled on Android 13+.", style_table_cell),
            Paragraph("Open App Info $\to$ Permissions $\to$ Enable 'Alarms & Reminders' and 'Notifications'.", style_table_cell)
        ],
        [
            Paragraph("<b>MediGuard Talk AI returns timeout</b>", style_table_cell_bold),
            Paragraph("Device is offline or Gemini API quota exhausted.", style_table_cell),
            Paragraph("Verify internet connection. System automatically falls back to Edge Function / RAG.", style_table_cell)
        ]
    ]
    t_trouble = Table(trouble_data, colWidths=[130, 160, 214])
    t_trouble.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 4),
        ('RIGHTPADDING', (0,0), (-1,-1), 4),
    ]))
    story.append(t_trouble)

    story.append(PageBreak())

    # =========================================================================
    # SECTION 11: SECURITY AND PRIVACY
    # =========================================================================
    story.append(Paragraph("SECTION 11: APPLICATION SECURITY, PRIVACY & PATIENT ISOLATION", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    p_sec = (
        "Medical records represent the most sensitive class of personal data. MediGuard implements a defense-in-depth "
        "security model combining cryptographic authentication, database-level authorization, and physical device isolation:<br/>"
        "• <b>PostgreSQL Row Level Security (RLS):</b> Rather than trusting the Android client to filter patient records, "
        "every table in Supabase enforces RLS. The PostgreSQL engine automatically appends <code>WHERE user_id = auth.uid()</code> "
        "to every SELECT, INSERT, UPDATE, and DELETE query. Even if an attacker compromises the mobile client, they cannot read another patient's medicines.<br/>"
        "• <b>Storage Bucket Isolation:</b> Uploaded prescription scans are stored in the Supabase Storage bucket <code>prescriptions</code> "
        "under patient-specific directories: <code>{user_id}/{document_uuid}.jpg</code>. Storage RLS policies permit file retrieval only if "
        "<code>(storage.foldername(name))[1] = auth.uid()::text</code> or if the requester possesses an authenticated <code>ADMIN</code> role.<br/>"
        "• <b>Administrative Audit Trail:</b> Whenever an administrator views a prescription or chat history (<code>AdminRepositoryImpl.kt</code>), "
        "a mandatory audit entry is written to <code>public.admin_audit_logs</code> recording the admin ID, patient ID, document ID, timestamp, and clinical reason.<br/>"
        "• <b>Multi-User Device Sanitization:</b> Logging out invokes <code>LogoutSecurityTest</code>-verified cleanup, clearing authentication tokens, "
        "canceling AlarmManager alarms, and purging in-memory state to protect shared family devices."
    )
    story.append(Paragraph(p_sec, style_body))

    story.append(Spacer(1, 8))
    story.append(Paragraph("SECTION 12: TESTING, VERIFICATION & QUALITY ASSURANCE", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    p_test = (
        "The MediGuard codebase includes a comprehensive suite of automated JUnit 4 unit tests covering critical clinical pathways. "
        "Running <code>.\\gradlew.bat testDebugUnitTest</code> executes all suites in approximately 30 seconds with 100% pass rates:"
    )
    story.append(Paragraph(p_test, style_body))

    test_data = [
        [Paragraph("<b>Test Suite File</b>", style_table_header), Paragraph("<b>Verification Scope</b>", style_table_header), Paragraph("<b>Observed Result</b>", style_table_header)],
        [Paragraph("<code>TimeParseTest.kt</code>", style_table_cell_bold), Paragraph("Tests 12H, 24H, dot-separator ('5.00 p.m'), and non-standard time formatting.", style_table_cell), Paragraph("<font color='#0D9488'><b>PASSED</b></font> (All cases match)", style_table_cell)],
        [Paragraph("<code>PrescriptionParserTest.kt</code>", style_table_cell_bold), Paragraph("Verifies OCR text parsing, strength regex, form extraction, and form-keyword exclusion.", style_table_cell), Paragraph("<font color='#0D9488'><b>PASSED</b></font> (Zero false medicines)", style_table_cell)],
        [Paragraph("<code>AdminSecurityUnitTest.kt</code>", style_table_cell_bold), Paragraph("Validates role-based navigation, admin token authorization, and audit log triggers.", style_table_cell), Paragraph("<font color='#0D9488'><b>PASSED</b></font> (Unauthorized blocked)", style_table_cell)],
        [Paragraph("<code>AdherenceCalculatorTest.kt</code>", style_table_cell_bold), Paragraph("Calculates adherence percentage based on taken vs scheduled dose counts.", style_table_cell), Paragraph("<font color='#0D9488'><b>PASSED</b></font> (Mathematical accuracy)", style_table_cell)],
        [Paragraph("<code>SyncLogicTest.kt</code>", style_table_cell_bold), Paragraph("Ensures local medicine syncStatus updates do not cascade-delete schedules.", style_table_cell), Paragraph("<font color='#0D9488'><b>PASSED</b></font> (Schedules preserved)", style_table_cell)],
        [Paragraph("<code>LogoutSecurityTest.kt</code>", style_table_cell_bold), Paragraph("Verifies session revocation, local cache sanitization, and alarm cancellation.", style_table_cell), Paragraph("<font color='#0D9488'><b>PASSED</b></font> (Zero data leakage)", style_table_cell)]
    ]
    t_test = Table(test_data, colWidths=[150, 244, 110])
    t_test.setStyle(TableStyle([
        ('BACKGROUND', (0,0), (-1,0), PRIMARY),
        ('GRID', (0,0), (-1,-1), 0.5, BORDER_LIGHT),
        ('ROWBACKGROUNDS', (0,1), (-1,-1), [colors.white, BG_LIGHT]),
        ('VALIGN', (0,0), (-1,-1), 'TOP'),
        ('TOPPADDING', (0,0), (-1,-1), 3.5),
        ('BOTTOMPADDING', (0,0), (-1,-1), 3.5),
        ('LEFTPADDING', (0,0), (-1,-1), 5),
        ('RIGHTPADDING', (0,0), (-1,-1), 5),
    ]))
    story.append(t_test)

    story.append(PageBreak())

    # =========================================================================
    # SECTION 13 & 14: DESIGN DECISIONS & LIMITATIONS
    # =========================================================================
    story.append(Paragraph("SECTION 13: PERFORMANCE OPTIMIZATION & DESIGN DECISIONS", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))
    
    p_opt = (
        "1. <b>XML Layouts vs Jetpack Compose:</b> XML layouts with ViewBinding were chosen for maximum backward compatibility "
        "(minSdk 26), predictable view recycling performance with complex RecyclerView timelines, and lower build/recompilation overhead.<br/>"
        "2. <b>AlarmManager vs WorkManager for Reminders:</b> WorkManager batches jobs to optimize battery and enforces a minimum 15-minute "
        "periodic interval, making it unsuitable for exact medical alerts. AlarmManager with <code>setExactAndAllowWhileIdle</code> guarantees "
        "to-the-minute execution.<br/>"
        "3. <b>On-Device OCR vs Cloud Vision API:</b> Using Google ML Kit directly on the phone eliminates cloud processing costs, provides "
        "instantaneous sub-second results, operates completely offline, and prevents unencrypted patient prescription images from traversing third-party networks."
    )
    story.append(Paragraph(p_opt, style_body))

    story.append(Spacer(1, 8))
    story.append(Paragraph("SECTION 14: LIMITATIONS, VULNERABILITIES & FUTURE ROADMAP", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    p_lim = (
        "Honesty during academic evaluation is paramount. Every student should know their system's actual boundaries:<br/>"
        "• <b>Doctor Handwriting Variability:</b> While ML Kit excels on printed labels and clear handwriting, severe cursive or degraded paper prescriptions require manual user review in <code>PrescriptionReviewFragment.kt</code>.<br/>"
        "• <b>Manufacturer-Specific OS Killers:</b> Aggressive battery savers on certain OEM devices (e.g., Xiaomi MIUI, Huawei EMUI, Oppo ColorOS) "
        "can occasionally kill background processes unless the user manually grants 'Auto-start' and 'No battery restrictions' permissions.<br/>"
        "• <b>Cloud AI Quota & Latency:</b> MediGuard Talk depends on the Google Gemini API. If the phone loses connectivity, it cannot answer new general medical questions, though all core medication reminders function 100% offline.<br/>"
        "• <b>Future Roadmap:</b> Planned enhancements include on-device quantized LLM inference (Gemini Nano / MediaPipe), multilingual Hindi/Tamil audio prescription reading, and Bluetooth smart pill-dispenser integration."
    )
    story.append(Paragraph(p_lim, style_body))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 15: 100+ PROFESSOR VIVA QUESTIONS WITH MODEL ANSWERS
    # =========================================================================
    story.append(Paragraph("SECTION 15: 100+ PROFESSOR VIVA QUESTIONS WITH ANSWERS", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    viva_qa = [
        # Category A: Basic Project Questions
        ("Q1: What is MediGuard in one sentence?",
         "MediGuard is an offline-first Android healthcare application that combines exact hardware medication alarm scheduling, on-device OCR prescription digitization, and clinical AI chat to maximize patient medication adherence."),
        ("Q2: What primary problem does MediGuard solve?",
         "It eliminates unintentional medication non-adherence caused by forgetfulness, complicated multi-drug schedules, illegible doctor prescriptions, and ambiguous food timings."),
        ("Q3: Who are the target users of this application?",
         "Patients with chronic illnesses requiring daily medications, elderly polypharmacy patients, caregivers, and medical administrators."),
        ("Q4: What makes MediGuard unique compared to a standard clock alarm?",
         "Standard clock alarms lack clinical context. MediGuard integrates dosage details, food timings, adherence history tracking, lockscreen Take/Skip actions, prescription scanning, and AI guidance."),
        ("Q5: Is MediGuard an online-only app or an offline-first app?",
         "MediGuard is strictly offline-first. All medicine records, reminders, and history are stored locally in Room SQLite. Cloud sync occurs in the background when connectivity exists."),
        ("Q6: What is the minimum and target Android SDK version?",
         "The minimum SDK is API 26 (Android 8.0 Oreo), and the target SDK is API 34 (Android 14)."),
        ("Q7: What programming language was used, and why?",
         "100% Kotlin. It provides compile-time null safety, coroutine concurrency, concise syntax, and is Google's official preferred language for Android."),
        ("Q8: How does MediGuard calculate medication adherence?",
         "Adherence percentage = (Total Taken Doses / Total Scheduled Doses) * 100, computed reactively in AdherenceCalculator.kt and HomeViewModel.kt."),
        ("Q9: What happens if a patient misses a medication dose?",
         "The dose is recorded as 'SKIPPED' or 'MISSED' in the local dose_history table, adherence rate recalculates downward, and the next day's alarm is automatically scheduled."),
        ("Q10: Does MediGuard provide medical diagnoses?",
         "No. MediGuard explicitly displays disclaimers stating that all information is for patient awareness and adherence support, not a substitute for a licensed physician."),

        # Category B: Android & Kotlin Questions
        ("Q11: Why is Kotlin preferred over Java for modern Android development?",
         "Kotlin eliminates NullPointerExceptions via nullable types (?), provides coroutines for lightweight threading, reduces boilerplate via data classes, and offers extension functions."),
        ("Q12: What is an Activity in Android?",
         "An Activity represents a single, focused window with a user interface. In MediGuard, MainActivity.kt serves as the single host container for all screens."),
        ("Q13: What is a Fragment and why did you use it?",
         "A Fragment represents a modular, reusable portion of UI hosted inside an Activity. We used the Single-Activity Multiple-Fragment pattern via Jetpack Navigation."),
        ("Q14: What is the Android Jetpack Navigation Component?",
         "A framework that manages in-app screen transitions, backstack operations, safe argument passing, and bottom navigation bar binding using nav_graph.xml."),
        ("Q15: What is a ViewModel and what problem does it solve?",
         "A ViewModel stores and manages UI-related data in a lifecycle-conscious way, allowing data to survive configuration changes like screen rotations."),
        ("Q16: What is the difference between LiveData and StateFlow?",
         "LiveData is an Android-specific lifecycle-aware data holder. StateFlow is a Kotlin Coroutines-native state-holder Flow that requires an initial value and is platform-agnostic."),
        ("Q17: What are Kotlin Coroutines?",
         "A lightweight concurrency framework that executes asynchronous, non-blocking tasks on specific dispatchers (Dispatchers.IO, Dispatchers.Main) without freezing the UI."),
        ("Q18: What is the purpose of AndroidManifest.xml?",
         "It is the root application descriptor declaring application components (Activities, Services, Receivers), permissions, theme, and package identity to the Android OS."),
        ("Q19: What is Gradle in Android?",
         "Gradle is an advanced build automation tool that compiles source code, manages dependencies, merges resources, and packages the final APK."),
        ("Q20: What is the difference between compileSdk and minSdk?",
         "minSdk (26) defines the lowest Android version capable of running the app. compileSdk (34) defines the API version against which the source code is compiled."),

        # Category C: Architecture Questions
        ("Q21: Which architectural pattern does MediGuard follow?",
         "Model-View-ViewModel (MVVM) coupled with the Repository Pattern."),
        ("Q22: Why not put all the database and network code directly in the Fragment?",
         "That violates the Single Responsibility Principle, creates massive unmaintainable files, leaks UI memory on orientation change, and makes automated unit testing impossible."),
        ("Q23: What is the Repository Pattern?",
         "A design pattern that mediates between different data sources (local Room database vs remote Supabase backend) and provides a clean, unified API to the ViewModel."),
        ("Q24: What is the 'Single Source of Truth' in MediGuard?",
         "The local Room SQLite database is the Single Source of Truth. The UI always renders data from Room, and remote network sync updates Room in the background."),
        ("Q25: Does MediGuard use Dependency Injection?",
         "It uses ViewModelFactory and Singleton service accessors (SupabaseService, ReminderManager, AppDatabase.getInstance()) for lightweight, modular dependency provisioning."),
        ("Q26: What happens inside ViewModel when a screen rotates?",
         "The Fragment is destroyed and recreated, but the ViewModel instance remains retained in memory by the Android ViewModelStore until the Fragment finishes completely."),
        ("Q27: How does data flow from the database to the UI in MediGuard?",
         "Room DAO emits a Kotlin Flow -> Repository exposes Flow -> ViewModel transforms state via StateFlow -> Fragment observes and renders updates using ViewBinding."),
        ("Q28: Why is MVVM better than MVC in Android?",
         "In MVC, the Activity acts as both View and Controller, causing tight coupling. In MVVM, ViewModel knows nothing about the View, eliminating memory leaks."),
        ("Q29: How are background threads handled during database queries?",
         "Room queries are marked as suspend functions or return Flow, executed automatically on Dispatchers.IO to ensure zero main-thread UI frame dropping."),
        ("Q30: What is ViewBinding and why is it better than findViewById?",
         "ViewBinding generates compile-time null-safe and type-safe binding classes for XML layouts, eliminating ClassCastExceptions and runtime findViewById overhead."),

        # Category D: Database & Persistence Questions
        ("Q31: What is Room in Android?",
         "Room is an abstraction layer and Object-Relational Mapping (ORM) library built on top of SQLite, providing compile-time query verification and Kotlin Flow integration."),
        ("Q32: Is Room a database engine itself?",
         "No. Room is an ORM library. The underlying database engine embedded in the Android operating system is SQLite."),
        ("Q33: What are the three primary components of Room?",
         "@Database (main access point and schema holder), @Entity (table structure data classes), and @Dao (Data Access Object containing SQL query methods)."),
        ("Q34: How many entities are defined in MediGuard's Room database?",
         "6 entities: UserEntity, MedicineEntity, ScheduleEntity, DoseHistoryEntity, DocumentEntity, and MessageEntity (Database Version 8)."),
        ("Q35: What is a Room database migration?",
         "A mechanism that alters existing local SQLite tables (adding columns, renaming tables) between version bumps without destroying or wiping existing patient records."),
        ("Q36: What is the remote database technology used?",
         "Supabase PostgreSQL (Version 15+), an enterprise open-source relational database hosting tables, views, vector embeddings, and security policies."),
        ("Q37: Why do you need both Room and PostgreSQL?",
         "Room provides zero-latency offline persistence on the device. PostgreSQL provides universal cloud synchronization, backup, and multi-user data sharing."),
        ("Q38: What is a foreign key in Room and how is it used?",
         "A constraint linking two tables. In ScheduleEntity, medicineId is a foreign key referencing medicines(id) with ON DELETE CASCADE to prevent orphaned schedules."),
        ("Q39: What is soft-delete and why is it used in MediGuard?",
         "Instead of executing a hard DELETE, MediGuard sets deletedAt = timestamp. This allows SyncWorker to synchronize deletions to the cloud before purging locally."),
        ("Q40: How does MediGuard resolve data sync conflicts?",
         "It uses timestamp-based conflict resolution (Last Write Wins) using updatedAt epoch timestamps, filtered by user_id to prevent overwrite conflicts."),

        # Category E: Reminders & Notifications Questions
        ("Q41: Why does MediGuard use AlarmManager instead of WorkManager for medication alarms?",
         "WorkManager is designed for deferrable batch tasks and respects battery constraints, delaying jobs up to 15-90 minutes. AlarmManager guarantees exact-minute firing."),
        ("Q42: What is Doze Mode and how does MediGuard overcome it?",
         "Doze Mode puts the CPU to sleep when the device is stationary. MediGuard uses AlarmManager.setExactAndAllowWhileIdle() which wakes the CPU from deep sleep."),
        ("Q43: What Android permissions are needed for exact alarms?",
         "android.permission.SCHEDULE_EXACT_ALARM (Android 12+) and android.permission.USE_EXACT_ALARM (Android 13+), along with POST_NOTIFICATIONS."),
        ("Q44: What happens to scheduled alarms when the phone is rebooted?",
         "Android OS wipes AlarmManager queues on power-off. MediGuard's ReminderReceiver listens for ACTION_BOOT_COMPLETED and reschedules all active alarms from Room."),
        ("Q45: What is a Notification Channel in Android?",
         "Introduced in Android 8.0 (API 26), it categorizes app notifications. MediGuard creates the 'mediguard_reminders' channel with IMPORTANCE_HIGH and custom audio."),
        ("Q46: How does the patient record taking a pill directly from the lockscreen?",
         "The notification displays an action button with a PendingIntent pointing to ReminderReceiver. It logs 'TAKEN' in dose_history without opening the app."),
        ("Q47: What is a WakeLock and why is it used in ReminderReceiver?",
         "A WakeLock prevents the device CPU from going back to sleep while ReminderReceiver processes the alarm event and displays the heads-up notification."),
        ("Q48: What is NotificationSoundManager?",
         "A custom utility that plays MediGuard's signature 2.2-second offline chime (mediguard_default_notification.wav) or user-selected custom system ringtones."),
        ("Q49: How does MediGuard format reminder times?",
         "TimeParser.kt normalizes all inputs into standardized 12-hour ('08:00 AM') and 24-hour ('08:00') formats, handling dot separators ('5.00 p.m') gracefully."),
        ("Q50: Can a patient edit a reminder time?",
         "Yes. Updating a medicine schedule cancels the existing AlarmManager PendingIntent by its unique request code and schedules the new time."),

        # Category F: AI, OCR & RAG Questions
        ("Q51: Which exact AI model is integrated for medical Q&A in MediGuard?",
         "Google Gemini 2.5 Flash (gemini-2.5-flash) as the primary multimodal model, with gemini-2.5-flash-lite as the low-latency fallback."),
        ("Q52: Is Google Gemini running on the phone or on a cloud server?",
         "It runs on Google's cloud server infrastructure, accessed via secure HTTPS REST API calls from MedicalRagService.kt."),
        ("Q53: What OCR technology is used for prescription scanning?",
         "Google ML Kit Text Recognition (v16.0.0), running 100% on-device using native compiled C++ neural pipeline libraries."),
        ("Q54: Does ML Kit OCR require an internet connection?",
         "No. ML Kit Text Recognition processes camera and gallery images completely offline on the phone's CPU and NPU."),
        ("Q55: What is the difference between OCR and an LLM?",
         "OCR (Optical Character Recognition) extracts raw text characters from pixel images. An LLM (Large Language Model) understands natural language and reasons over text."),
        ("Q56: What is Retrieval-Augmented Generation (RAG)?",
         "A technique where an AI query first retrieves verified factual chunks from an external database and injects them into the LLM prompt to eliminate hallucinations."),
        ("Q57: What clinical database is used for MediGuard's RAG system?",
         "The official openFDA pharmaceutical drug labeling database, containing verified indications, contraindications, adverse reactions, and dosages."),
        ("Q58: What is pgvector in Supabase?",
         "An open-source PostgreSQL extension that enables vector storage and high-speed similarity search (cosine distance) for high-dimensional AI embeddings."),
        ("Q59: What embedding model is used for the vector database?",
         "Google Gemini gemini-embedding-001 producing 1536-dimensional embeddings stored in the medical_knowledge_chunks table."),
        ("Q60: How does MediGuard prevent the AI from generating dangerous medical advice?",
         "Through low temperature (0.4), prompt guardrails prohibiting dosage modifications without doctor approval, openFDA citations, and mandatory clinical disclaimers."),

        # Category G: Security & Backend Questions
        ("Q61: What is Supabase?",
         "An open-source Firebase alternative built on PostgreSQL, providing authentication (GoTrue), database (PostgREST), file storage, and edge functions."),
        ("Q62: What is Row Level Security (RLS)?",
         "A PostgreSQL feature where the database engine itself enforces row-by-row authorization rules based on auth.uid(), preventing cross-patient data access."),
        ("Q63: Can one patient view another patient's prescriptions?",
         "No. Both the PostgreSQL documents table and the Supabase Storage prescriptions bucket enforce strict RLS checks: (storage.foldername(name))[1] = auth.uid()."),
        ("Q64: How does MediGuard differentiate between standard patients and administrators?",
         "The profiles table contains a 'role' column ('USER' vs 'ADMIN'). The PostgreSQL is_admin() function validates administrative privileges before granting access."),
        ("Q65: What is an Admin Audit Log?",
         "An immutable log table (admin_audit_logs) that records every instance an administrator accesses patient documents, recording admin ID, patient ID, and reason."),
        ("Q66: How are user passwords stored in Supabase?",
         "Passwords are never stored in plaintext. Supabase GoTrue hashes passwords using bcrypt with a cryptographic salt on the server side."),
        ("Q67: How does the Android app authenticate requests to Supabase?",
         "It transmits an HTTP Authorization header containing a signed JSON Web Token (JWT Bearer token) generated during user login."),
        ("Q68: What is WorkManager and what does SyncWorker do?",
         "WorkManager is a Jetpack library for deferrable background jobs. SyncWorker uploads local pending Room records and downloads remote updates when connected."),
        ("Q69: What happens if the network disconnects during a sync operation?",
         "WorkManager catches the IOException and returns Result.retry(). It automatically reschedules the sync using exponential backoff."),
        ("Q70: How does MediGuard protect against API key exposure in decompiled APKs?",
         "Sensitive service-role keys are kept strictly on the backend. Only the public anon key and restricted Gemini API keys are configured via BuildConfig."),

        # Category H: Testing & Build Questions
        ("Q71: What is a unit test in Android?",
         "A test that verifies the logic of an isolated class or function without launching an emulator, running directly on the local development machine JVM."),
        ("Q72: What command runs all unit tests in the project?",
         ".\\gradlew.bat testDebugUnitTest"),
        ("Q73: What command builds the debug APK?",
         ".\\gradlew.bat assembleDebug"),
        ("Q74: Where is the generated APK located?",
         "app/build/outputs/apk/debug/app-debug.apk (approximately 54.2 MB)."),
        ("Q75: What is the difference between a debug APK and a release APK?",
         "A debug APK is signed with a default development debug.keystore and includes debugging symbols. A release APK is minified, obfuscated via R8, and signed with a private key."),
        ("Q76: Why did earlier test builds fail with 'App not installed as package appears to be invalid'?",
         "The Android Gradle Plugin automatically injected android:testOnly='true' into debug builds, which the Android Package Installer blocks on direct APK installations."),
        ("Q77: How was the 'testOnly' issue solved?",
         "By configuring android.injected.testOnly=false in gradle.properties and adding tools:remove='android:testOnly' in AndroidManifest.xml."),
        ("Q78: Why was the shared APK 26 MB while the PC build was 54 MB?",
         "Android Studio deployment optimized transfer speed by packaging only the phone's arm64-v8a architecture. Setting android.buildOnlyTargetAbi=false forces all 4 ABIs."),
        ("Q79: What four CPU architectures (ABIs) are supported?",
         "arm64-v8a (modern 64-bit phones), armeabi-v7a (older 32-bit phones), x86_64 (modern 64-bit emulators), and x86 (32-bit emulators)."),
        ("Q80: What is R8 in the Android build system?",
         "R8 is Android's code shrinker, optimizer, and obfuscator that converts Java bytecode into optimized Dalvik Executable (.dex) code while stripping unused classes."),

        # Category I: Challenging & Viva Defense Questions
        ("Q81: What happens if the patient takes a medicine without an internet connection?",
         "The dose is instantly recorded in the local Room SQLite database with syncStatus = 'PENDING_INSERT'. Adherence updates immediately. It syncs to Supabase when reconnected."),
        ("Q82: What happens if two devices update the same medicine while offline?",
         "MediGuard compares updatedAt epoch timestamps. The update with the newer timestamp takes precedence (Last Write Wins strategy)."),
        ("Q83: Why didn't you use Jetpack Compose for the user interface?",
         "XML layouts with ViewBinding offer guaranteed stability across minSdk 26, superior RecyclerView layout performance for complex medical timelines, and lower compilation overhead."),
        ("Q84: Can MediGuard's OCR read cursive handwriting from any doctor?",
         "ML Kit handles clear printed labels and standard handwriting well. For highly cursive handwriting, MediGuard displays an editable confirmation sheet so patients can verify."),
        ("Q85: How do you know the AI won't recommend a fatal medicine dose?",
         "The system prompt strictly prohibits dose alterations, temperature is locked at 0.4 for deterministic responses, and openFDA RAG grounds all medical statements."),
        ("Q86: How does the application prevent cross-user data leakage on shared family phones?",
         "During logout, MediGuard revokes the GoTrue auth session, cancels all active AlarmManager hardware alarms, and sanitizes local caches."),
        ("Q87: What is the purpose of the SyncManager class?",
         "SyncManager provides a centralized programmatic entry point to trigger immediate one-time background syncs using WorkManager."),
        ("Q88: Why are Room schemas exported to JSON files in the schemas/ directory?",
         "To allow Room's compiler to verify migration paths and ensure database upgrades between version 1 and 8 preserve all existing patient data."),
        ("Q89: How does MediGuard handle Indian medicine brand names?",
         "The system prompt instructs Gemini AI to map generic active ingredients to common Indian market brand names (e.g. Paracetamol -> Dolo 650, Crocin, Calpol)."),
        ("Q90: What is the role of MedicalReportParser.kt?",
         "It detects whether an uploaded document is an Rx Prescription, Discharge Summary, or Lab Test Report, routing it to the appropriate heuristic extractor."),
        ("Q91: What is the purpose of the 'SyncStatus' enum across all entities?",
         "It tracks synchronization states: 'LOCAL_ONLY' (offline), 'PENDING_INSERT' (queued for upload), 'SYNCED' (in sync), 'PENDING_UPDATE', and 'PENDING_DELETE'."),
        ("Q92: How are prescription photos protected in transit to Supabase Storage?",
         "All transfers use TLS 1.3 encryption over HTTPS with authentication JWT headers. Files are written to sandboxed directories matching the patient's UUID."),
        ("Q93: What happens if an exact alarm fires while the patient is on a phone call?",
         "The notification sound plays at the system notification stream volume without interrupting the call audio, displaying a non-intrusive high-priority heads-up banner."),
        ("Q94: What is the function of NotificationSoundManager.resetToDefaultSound()?",
         "It reverts custom notification sounds back to MediGuard's packaged offline audio chime (mediguard_default_notification.wav)."),
        ("Q95: How is battery consumption minimized in MediGuard?",
         "Alarms only run at the exact minute scheduled (zero polling loops), OCR runs on-device in under a second, and WorkManager syncs only when network is available."),
        ("Q96: What is the purpose of the match_medical_knowledge() RPC in PostgreSQL?",
         "It takes a 1536-dimensional query embedding and performs a fast HNSW cosine similarity search over openFDA drug labels, returning top clinical chunks."),
        ("Q97: What is an Android PendingIntent?",
         "A token given to a foreign application (like Android OS AlarmManager or NotificationManager) granting it permission to execute a predefined Intent on our behalf."),
        ("Q98: What would happen if you didn't specify FLAG_IMMUTABLE on PendingIntents?",
         "On Android 12+ (API 31+), the system throws an IllegalArgumentException. MediGuard explicitly specifies PendingIntent.FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE."),
        ("Q99: What is the most challenging bug you solved during development?",
         "Resolving the 26 MB vs 54 MB APK issue and the 'App not installed as package appears to be invalid' error caused by Android Studio's default testOnly flag injection."),
        ("Q100: If you had another month to work on MediGuard, what would you add?",
         "On-device quantized LLM inference (Gemini Nano) for fully offline AI chat, regional audio readouts in Tamil and Hindi, and Bluetooth smart pill-dispenser hardware sync.")
    ]

    for q, a in viva_qa:
        story.append(Paragraph(f"<b>{q}</b>", style_qa_q))
        story.append(Paragraph(a, style_qa_a))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 16: HOW TO PRESENT AND DEFEND THE PROJECT
    # =========================================================================
    story.append(Paragraph("SECTION 16: HOW TO PRESENT & DEFEND THE PROJECT", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    story.append(Paragraph("16.1 Presentation Scripts by Duration", style_h2))

    p_30s = (
        "<b>A. The 30-Second Elevator Pitch:</b><br/>"
        "<i>'Good morning, Professor. MediGuard is an offline-first Android healthcare application designed to solve patient medication non-adherence. "
        "It features exact hardware medication alarms that bypass Android battery sleep, on-device OCR prescription scanning using Google ML Kit, "
        "and clinical AI assistance powered by Google Gemini 2.5 and openFDA drug knowledge retrieval. It stores all medical data locally in Room SQLite "
        "for instant offline access and synchronizes securely with Supabase PostgreSQL using strict Row Level Security.'</i>"
    )
    story.append(Paragraph(p_30s, style_body))
    story.append(Spacer(1, 4))

    p_2m = (
        "<b>B. The 2-Minute Technical Summary:</b><br/>"
        "<i>'Over 50% of chronic patients suffer from medication non-adherence due to confusing schedules, polypharmacy, and illegible handwritten prescriptions. "
        "MediGuard solves this through a three-tier architecture:<br/>"
        "First, for reliability, we built an offline-first local database using Android Room (SQLite version 8). Reminders are scheduled via AlarmManager "
        "exact alarms with Doze Mode bypass and boot receivers, guaranteeing they fire on the exact minute without internet connectivity.<br/>"
        "Second, to eliminate manual data entry errors, we implemented Google ML Kit Text Recognition to scan prescription slips on-device in under a second, "
        "using regular expressions to parse drug names, dosages, and daily frequencies.<br/>"
        "Third, for clinical patient guidance, MediGuard Talk integrates Google Gemini 2.5 Flash with openFDA Retrieval-Augmented Generation (RAG) to answer "
        "food timing, dosage, and side effect doubts with verifiable FDA DailyMed citations.<br/>"
        "All cloud synchronization and authentication is handled by Supabase PostgreSQL, protected by Row Level Security policies so no patient's data can ever leak.'</i>"
    )
    story.append(Paragraph(p_2m, style_body))
    story.append(Spacer(1, 4))

    p_10m = (
        "<b>C. The 10-Minute Live Demonstration Sequence:</b><br/>"
        "1. <b>Cold Launch & Home Dashboard:</b> Open MediGuard. Point out that the app opens in clean Light Mode. Show the daily adherence progress card and today's medication timeline.<br/>"
        "2. <b>Demonstrate Add Medicine:</b> Tap '+ Add Medicine'. Enter 'Amoxicillin', '500mg', '1 Tablet', frequency 'Twice Daily (BD)', and set a reminder for 2 minutes from now. Show that it immediately appears in the Room database and Home timeline.<br/>"
        "3. <b>Demonstrate Exact Hardware Reminder:</b> Lock the phone. Wait for the exact minute. Show the phone screen waking up with the heads-up notification and audio chime. Tap the lockscreen 'Take' button. Re-open the app to show adherence percentage dynamically recalculating upwards.<br/>"
        "4. <b>Demonstrate On-Device OCR Scanning:</b> Navigate to Prescription Scanner. Select a sample prescription image. Show ML Kit extracting the text in real-time on-device, parsing drug entities into an editable review sheet.<br/>"
        "5. <b>Demonstrate MediGuard Talk AI:</b> Open MediGuard Talk. Type: <i>'Can I take Dolo 650 on an empty stomach?'</i> Show the structured Gemini AI response detailing uses, food timings (take after food), precautions, and brand names in under 2 seconds.<br/>"
        "6. <b>Demonstrate Cloud Sync & Admin Viewer:</b> Log out and log into an Admin account. Open the Admin Prescription Viewer to show patient prescriptions and audit logging verification."
    )
    story.append(Paragraph(p_10m, style_body))

    story.append(PageBreak())

    # =========================================================================
    # SECTION 17: ONE-PAGE LAST-MINUTE REVISION SHEET
    # =========================================================================
    story.append(Paragraph("SECTION 17: ONE-PAGE LAST-MINUTE VIVA REVISION CHEAT SHEET", style_h1))
    story.append(HRFlowable(width="100%", thickness=1.5, color=PRIMARY, spaceBefore=2, spaceAfter=8))

    cheat_sheet_meta = """
    <b>Project Title:</b> MediGuard (Mobile Medication Adherence & Clinical Assistant)<br/>
    <b>Language & Target:</b> 100% Kotlin 1.9.22 • minSdk 26 (Android 8.0) • compileSdk 34 (Android 14) • JVM 17<br/>
    <b>Architecture:</b> MVVM + Repository Pattern (Single Source of Truth: Room SQLite)<br/>
    <b>Local Database:</b> Room 2.6.1 (SQLite v8) • 6 Entities: users, medicines, schedules, dose_history, documents, messages<br/>
    <b>Cloud Backend:</b> Supabase (PostgreSQL 15+, GoTrue Auth, Storage, Edge Functions, pgvector RAG)<br/>
    <b>AI Models:</b> Google Gemini 2.5 Flash / Flash-Lite API (Multimodal LLM) + Google ML Kit OCR v16.0.0 (On-Device)<br/>
    <b>Reminder Engine:</b> AlarmManager.setExactAndAllowWhileIdle (RTC_WAKEUP) + BroadcastReceiver + High-Priority Notification Channel<br/>
    <b>Security:</b> PostgreSQL Row Level Security (RLS: auth.uid() = user_id), EncryptedSharedPreferences, Admin Audit Logging<br/>
    <b>APK Details:</b> Standalone Universal APK (54.2 MB) containing 4 CPU architectures (arm64-v8a, armeabi-v7a, x86, x86_64)
    """
    story.append(make_callout(cheat_sheet_meta, "MEDIGUARD AT A GLANCE — KEY SPECIFICATIONS", PRIMARY, colors.HexColor("#F0FDF4")))
    story.append(Spacer(1, 8))

    story.append(Paragraph("Top 10 High-Frequency Viva Questions & Instant Answers", style_h2))
    cheat_qa = [
        ("1. Why MVVM?", "ViewModels survive screen rotation; View observes StateFlow; zero UI memory leaks; 100% testable without emulator."),
        ("2. Why Room and not just SQLite?", "Room provides compile-time SQL query validation, automated database migrations, and native Kotlin Flow observation."),
        ("3. Why AlarmManager instead of WorkManager?", "WorkManager delays batch jobs by 15-90 minutes. AlarmManager setExactAndAllowWhileIdle wakes CPU at exact minute."),
        ("4. What is RAG?", "Retrieval-Augmented Generation: retrieves verified openFDA drug labels first, injecting them into Gemini prompt to stop hallucinations."),
        ("5. Is ML Kit OCR cloud or offline?", "100% on-device (offline). Native C++ libraries process camera bitmaps without internet, guaranteeing absolute privacy."),
        ("6. What is Row Level Security (RLS)?", "Database-level security in PostgreSQL where engine auto-enforces 'WHERE user_id = auth.uid()' on all queries."),
        ("7. What causes 'App not installed as package invalid'?", "AGP injected android:testOnly='true' into debug build. Fixed by setting android.injected.testOnly=false."),
        ("8. How is the app offline-first?", "All writes/reads target local Room SQLite first. UI renders from Room. SyncWorker pushes updates when connected."),
        ("9. What is a Kotlin Coroutine?", "A lightweight thread abstraction running asynchronous non-blocking work on Dispatchers.IO without freezing main UI."),
        ("10. What is your Single Source of Truth?", "The local Room SQLite database. Remote Supabase updates Room, and Room flows reactively update the UI.")
    ]
    for q, a in cheat_qa:
        story.append(Paragraph(f"• <b>{q}</b> <font color='#1E293B'>{a}</font>", style_body))

    # Build PDF using NumberedCanvas
    doc.build(story, canvasmaker=NumberedCanvas)
    print(f"PDF Successfully Generated: {filename}")

if __name__ == "__main__":
    output_pdf = "MediGuard_Complete_Project_Documentation_and_Viva_Guide.pdf"
    if len(sys.argv) > 1:
        output_pdf = sys.argv[1]
    build_pdf(output_pdf)
