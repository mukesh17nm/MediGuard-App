import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";

/**
 * MediGuard Prescription Cloud Vision Edge Function
 * =================================================
 * Authenticated server-side proxy for optional handwriting transcription via Gemini Vision.
 *
 * Security & Privacy Controls:
 *   1. Strictly requires a valid authenticated Supabase user JWT (rejects anon/missing tokens).
 *   2. Strictly requires explicit `user_consent_granted === true` per request.
 *   3. Validates image MIME type (JPEG/PNG/WEBP) and enforces 20 MB decoded byte ceiling.
 *   4. Keeps GEMINI_API_KEY strictly server-side in Supabase Edge Function secrets.
 */

interface PrescriptionVisionRequest {
  image_base64?: string;
  image_mime_type?: string;
  user_consent_granted?: boolean;
}

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const ALLOWED_MIME_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
const MAX_IMAGE_BYTES = 20 * 1024 * 1024; // 20 MB

const PRESCRIPTION_TRANSCRIPTION_PROMPT = `You are an expert clinical document transcription AI specializing in doctor prescriptions.
Transcribe every handwritten and printed element of this medical document accurately.

CRITICAL PRESCRIPTION RULES:
1. Transcribe EVERY SINGLE medication visible.
2. For each medication, format on its own line:
   - Drug form (Tab. / Cap. / Syp. / Inj. / Oint.)
   - Medicine name (accurately deciphered)
   - Strength (e.g., 500mg, 40mg)
   - Frequency schedule (e.g., 1-0-1, OD, BD, TDS)
   - Food timing (e.g., after meals, before meals)
   - Duration (e.g., x 5 days, x 1 week)

Output plain clean text without markdown formatting or conversational preamble.`;

function estimateBase64Bytes(base64: string): number {
  const clean = base64.replace(/\s+/g, "");
  if (!clean || clean.length % 4 !== 0 || !/^[A-Za-z0-9+/]+={0,2}$/.test(clean)) {
    return -1;
  }
  const padding = clean.endsWith("==") ? 2 : clean.endsWith("=") ? 1 : 0;
  return Math.floor((clean.length * 3) / 4) - padding;
}

serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return new Response(
      JSON.stringify({ error: "Method not allowed. Only POST requests are supported." }),
      { status: 405, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  }

  try {
    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const geminiApiKey = Deno.env.get("GEMINI_API_KEY") ?? "";

    if (!supabaseUrl || !supabaseAnonKey) {
      return new Response(
        JSON.stringify({ error: "Supabase environment is not configured." }),
        { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const authHeader = req.headers.get("Authorization");
    if (!authHeader || !authHeader.startsWith("Bearer ")) {
      return new Response(
        JSON.stringify({ error: "Missing or malformed Authorization header. Please sign in." }),
        { status: 401, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const token = authHeader.replace("Bearer ", "").trim();
    const supabase = createClient(supabaseUrl, supabaseAnonKey, {
      auth: { persistSession: false },
      global: { headers: { Authorization: `Bearer ${token}` } },
    });

    const { data: userData, error: userError } = await supabase.auth.getUser(token);
    if (userError || !userData?.user || userData.user.role === "anon") {
      return new Response(
        JSON.stringify({ error: "Unauthorized. An authenticated MediGuard user session is required." }),
        { status: 401, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    let body: PrescriptionVisionRequest;
    try {
      body = await req.json();
    } catch {
      return new Response(
        JSON.stringify({ error: "Invalid JSON request body." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    if (body.user_consent_granted !== true) {
      return new Response(
        JSON.stringify({
          error: "Explicit user consent is required before transmitting prescription images.",
        }),
        { status: 403, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const mimeType = (body.image_mime_type || "image/jpeg").trim().toLowerCase();
    if (!ALLOWED_MIME_TYPES.has(mimeType)) {
      return new Response(
        JSON.stringify({
          error: "Unsupported image MIME type. Only JPEG, PNG, and WEBP images are permitted.",
        }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const base64Data = (body.image_base64 || "").replace(/\s+/g, "");
    const decodedBytes = estimateBase64Bytes(base64Data);
    if (decodedBytes <= 0) {
      return new Response(
        JSON.stringify({ error: "Image payload is missing or not valid Base64." }),
        { status: 400, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    if (decodedBytes > MAX_IMAGE_BYTES) {
      return new Response(
        JSON.stringify({ error: "Image payload exceeds the 20 MB safety limit." }),
        { status: 413, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    if (!geminiApiKey) {
      return new Response(
        JSON.stringify({ error: "Cloud Vision AI service is not configured on the backend." }),
        { status: 503, headers: { ...corsHeaders, "Content-Type": "application/json" } }
      );
    }

    const models = ["gemini-2.5-flash", "gemini-2.5-flash-lite"];
    let lastStatus = 502;

    for (const model of models) {
      const geminiUrl = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`;
      const payload = {
        contents: [
          {
            role: "user",
            parts: [
              { text: PRESCRIPTION_TRANSCRIPTION_PROMPT },
              {
                inline_data: {
                  mime_type: mimeType,
                  data: base64Data,
                },
              },
            ],
          },
        ],
        generationConfig: {
          temperature: 0.1,
          maxOutputTokens: 2048,
        },
      };

      const resp = await fetch(geminiUrl, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": geminiApiKey,
        },
        body: JSON.stringify(payload),
        signal: AbortSignal.timeout(20000),
      });

      if (resp.ok) {
        const json = await resp.json();
        const extractedText = json.candidates?.[0]?.content?.parts?.[0]?.text?.trim() || "";
        if (extractedText) {
          return new Response(
            JSON.stringify({ text: extractedText, model }),
            { status: 200, headers: { ...corsHeaders, "Content-Type": "application/json" } }
          );
        }
      } else {
        lastStatus = resp.status;
        console.error(`Prescription vision Gemini model ${model} returned status ${resp.status}`);
      }
    }

    return new Response(
      JSON.stringify({
        error: `Cloud AI Vision could not extract readable text from this prescription (upstream status ${lastStatus}).`,
      }),
      { status: 502, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  } catch (err) {
    console.error("Unexpected error in prescription-vision:", err);
    return new Response(
      JSON.stringify({ error: "An unexpected error occurred during Cloud AI transcription." }),
      { status: 500, headers: { ...corsHeaders, "Content-Type": "application/json" } }
    );
  }
});
