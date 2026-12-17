import os, base64

os.makedirs('supabase/templates', exist_ok=True)


def load_drawable_data_uri(base_name: str) -> str:
    """Loads a drawable from res/drawable supporting .webp or .png and returns a data URI."""
    for ext, mime in [('webp', 'image/webp'), ('png', 'image/png')]:
        path = f'app/src/main/res/drawable/{base_name}.{ext}'
        if os.path.exists(path):
            with open(path, 'rb') as f:
                encoded = base64.b64encode(f.read()).decode('utf-8')
            return f'data:{mime};base64,{encoded}'
    raise FileNotFoundError(f'Missing drawable asset for {base_name} (.webp or .png)')


logo_data_uri = load_drawable_data_uri('mediguard_shield_logo')
illus_data_uri = load_drawable_data_uri('img_email_envelope_illus')

html_content = f'''<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>MediGuard Verification Code</title>
    <style>
        body {{
            margin: 0;
            padding: 0;
            background-color: #F8FAFC;
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;
            color: #0F172A;
            -webkit-font-smoothing: antialiased;
        }}
        .email-container {{
            max-width: 520px;
            margin: 32px auto;
            background: #FFFFFF;
            border-radius: 24px;
            overflow: hidden;
            border: 1px solid #E2E8F0;
            box-shadow: 0 4px 20px rgba(0, 0, 0, 0.04);
        }}
        .header-bar {{
            padding: 28px 32px 12px 32px;
            display: flex;
            align-items: center;
            justify-content: space-between;
        }}
        .brand-section {{
            display: flex;
            align-items: center;
            gap: 12px;
        }}
        .logo-img {{
            width: 38px;
            height: 44px;
            object-fit: contain;
        }}
        .brand-text h1 {{
            margin: 0;
            font-size: 20px;
            font-weight: 800;
            color: #0F172A;
            letter-spacing: -0.3px;
        }}
        .brand-text p {{
            margin: 2px 0 0 0;
            font-size: 11px;
            color: #64748B;
            font-weight: 500;
        }}
        .header-tag {{
            text-align: right;
        }}
        .header-tag span {{
            font-size: 12px;
            color: #64748B;
            font-weight: 600;
            display: block;
        }}
        .header-tag .bar {{
            width: 48px;
            height: 3px;
            background: #14B8A6;
            border-radius: 2px;
            margin-top: 4px;
            margin-left: auto;
        }}
        .illustration-container {{
            text-align: center;
            padding: 12px 24px 0 24px;
        }}
        .illustration-img {{
            max-width: 280px;
            width: 100%;
            height: auto;
            display: inline-block;
        }}
        .content-body {{
            padding: 0 36px 36px 36px;
            text-align: center;
        }}
        .main-heading {{
            font-size: 24px;
            font-weight: 800;
            color: #0F172A;
            margin: 16px 0 8px 0;
            letter-spacing: -0.5px;
        }}
        .sub-heading {{
            font-size: 14px;
            color: #475569;
            margin: 0 0 24px 0;
            line-height: 1.5;
        }}
        .code-box {{
            margin: 0 auto 24px auto;
            max-width: 360px;
            padding: 18px 24px;
            background: #FAFDFA;
            border: 2px dashed #34D399;
            border-radius: 16px;
            text-align: center;
        }}
        .otp-digits {{
            font-size: 38px;
            font-weight: 800;
            letter-spacing: 14px;
            color: #0D9488;
            font-family: 'SF Mono', Monaco, Consolas, 'Courier New', monospace;
            margin: 0;
            padding-left: 14px;
        }}
        .warning-card {{
            display: flex;
            align-items: center;
            background: #F0FDF4;
            border-radius: 14px;
            padding: 12px 18px;
            text-align: left;
            gap: 12px;
            max-width: 360px;
            margin: 0 auto 28px auto;
        }}
        .warning-icon {{
            width: 24px;
            height: 24px;
            min-width: 24px;
            background: #10B981;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            color: #FFFFFF;
            font-size: 14px;
            font-weight: bold;
        }}
        .warning-text h4 {{
            margin: 0;
            font-size: 13px;
            font-weight: 700;
            color: #065F46;
        }}
        .warning-text p {{
            margin: 2px 0 0 0;
            font-size: 12px;
            color: #047857;
        }}
        .footer-note {{
            font-size: 13px;
            color: #64748B;
            margin: 0 0 24px 0;
            line-height: 1.5;
            text-align: left;
            border-top: 1px solid #F1F5F9;
            padding-top: 20px;
        }}
        .signature {{
            text-align: left;
            font-size: 13px;
            color: #334155;
            line-height: 1.6;
        }}
        .signature strong {{
            color: #0F172A;
            font-weight: 700;
        }}
    </style>
</head>
<body>
    <div class="email-container">
        <!-- Top Header -->
        <table width="100%" cellpadding="0" cellspacing="0" style="padding: 28px 32px 12px 32px;">
            <tr>
                <td align="left" style="vertical-align: middle;">
                    <table cellpadding="0" cellspacing="0">
                        <tr>
                            <td style="vertical-align: middle; padding-right: 12px;">
                                <img src="{logo_data_uri}" width="38" height="44" alt="MediGuard Logo" style="display:block;" />
                            </td>
                            <td style="vertical-align: middle;">
                                <div style="font-size: 20px; font-weight: 800; color: #0F172A; line-height: 1.1;">MediGuard</div>
                                <div style="font-size: 11px; color: #64748B; font-weight: 500; margin-top: 3px;">Your Health. Our Priority.</div>
                            </td>
                        </tr>
                    </table>
                </td>
                <td align="right" style="vertical-align: middle;">
                    <div style="font-size: 12px; color: #64748B; font-weight: 600;">Account Verification</div>
                    <div style="width: 48px; height: 3px; background: #14B8A6; border-radius: 2px; margin-top: 4px; margin-left: auto;"></div>
                </td>
            </tr>
        </table>

        <!-- 3D Envelope & Shield Illustration -->
        <div style="text-align: center; padding: 12px 24px 0 24px;">
            <img src="{illus_data_uri}" width="280" alt="Email Verification" style="display: inline-block; max-width: 100%; height: auto;" />
        </div>

        <!-- Content Body -->
        <div class="content-body">
            <h2 class="main-heading">Verify your email address</h2>
            <p class="sub-heading">Use this one-time code to finish creating your MediGuard account.</p>

            <!-- 6-Digit OTP Box (GoTrue / Supabase variable: {{{{ .Token }}}}) -->
            <div class="code-box">
                <div class="otp-digits">{{{{ .Token }}}}</div>
            </div>

            <!-- Expiration Warning Callout -->
            <table width="100%" cellpadding="0" cellspacing="0" style="max-width: 360px; margin: 0 auto 28px auto; background: #F0FDF4; border-radius: 14px; padding: 12px 18px;">
                <tr>
                    <td width="32" style="vertical-align: middle;">
                        <div style="width: 24px; height: 24px; background: #10B981; border-radius: 50%; color: #FFFFFF; font-size: 13px; font-weight: bold; line-height: 24px; text-align: center;">✓</div>
                    </td>
                    <td style="vertical-align: middle; padding-left: 8px; text-align: left;">
                        <div style="font-size: 13px; font-weight: 700; color: #065F46;">This code expires soon.</div>
                        <div style="font-size: 12px; color: #047857; margin-top: 2px;">Never share it with anyone.</div>
                    </td>
                </tr>
            </table>

            <!-- Footer Message -->
            <div class="footer-note">
                If you didn't request this code, you can safely ignore this email.
            </div>

            <div class="signature">
                Thank you,<br>
                <strong>The MediGuard Team</strong>
            </div>
        </div>
    </div>
</body>
</html>'''

with open('supabase/templates/email_verification.html', 'w', encoding='utf-8') as f:
    f.write(html_content)

print('Generated supabase/templates/email_verification.html successfully!')
