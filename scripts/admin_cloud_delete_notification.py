#!/usr/bin/env python3
"""
MediGuard Admin Utility:
List or Delete broadcast notifications using administrative credentials.
Usage:
    python scripts/admin_cloud_delete_notification.py --list
    python scripts/admin_cloud_delete_notification.py --delete <notification_id>
"""

import os
import sys
import argparse
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')

SUPABASE_URL = os.environ.get('SUPABASE_URL', '').rstrip('/')
SERVICE_KEY = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

if not SUPABASE_URL or not SERVICE_KEY:
    print("Error: SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY missing from .env")
    sys.exit(1)

headers = {
    'apikey': SERVICE_KEY,
    'Authorization': f'Bearer {SERVICE_KEY}',
    'Content-Type': 'application/json'
}

def list_notifications():
    url = f"{SUPABASE_URL}/rest/v1/broadcast_notifications?select=id,title,category,target_audience,status,created_at&order=created_at.desc"
    resp = requests.get(url, headers=headers)
    if resp.status_code != 200:
        print(f"Failed to fetch notifications: HTTP {resp.status_code} - {resp.text}")
        return []
    notifications = resp.json()
    print(f"\n--- Total Broadcast Notifications in Supabase: {len(notifications)} ---")
    for idx, n in enumerate(notifications, 1):
        print(f"[{idx}] ID: {n.get('id')}")
        print(f"    Title: {n.get('title')}")
        print(f"    Category: {n.get('category')} | Audience: {n.get('target_audience')} | Status: {n.get('status')}")
        print(f"    Created At: {n.get('created_at')}\n")
    return notifications

def delete_notification(notif_id):
    url = f"{SUPABASE_URL}/rest/v1/broadcast_notifications?id=eq.{notif_id}"
    resp = requests.delete(url, headers=headers)
    if resp.status_code in [200, 204]:
        print(f"SUCCESS: Notification '{notif_id}' deleted permanently from Supabase.")
    else:
        print(f"FAILED: HTTP {resp.status_code} - {resp.text}")

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description="MediGuard Admin Notification Management")
    parser.add_argument('--list', action='store_true', help="List all notifications")
    parser.add_argument('--delete', type=str, help="UUID of notification to delete")
    args = parser.parse_args()

    if args.delete:
        delete_notification(args.delete)
    else:
        list_notifications()
