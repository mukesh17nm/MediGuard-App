import urllib.request
import urllib.parse
import json

def get_rxcui(drug_name):
    url = f"https://rxnav.nlm.nih.gov/REST/rxcui.json?name={urllib.parse.quote(drug_name)}"
    req = urllib.request.Request(url, headers={'User-Agent': 'MediGuard/1.0'})
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            data = json.loads(resp.read().decode('utf-8'))
            id_group = data.get('idGroup', {})
            rxnorm_ids = id_group.get('rxnormId', [])
            return rxnorm_ids[0] if rxnorm_ids else None
    except Exception as e:
        print(f"Error querying RxCUI for {drug_name}: {e}")
        return None

def get_rxnorm_properties(rxcui):
    if not rxcui:
        return None
    url = f"https://rxnav.nlm.nih.gov/REST/rxcui/{rxcui}/properties.json"
    req = urllib.request.Request(url, headers={'User-Agent': 'MediGuard/1.0'})
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            data = json.loads(resp.read().decode('utf-8'))
            return data.get('properties', {})
    except Exception as e:
        print(f"Error querying properties for {rxcui}: {e}")
        return None

if __name__ == "__main__":
    test_drugs = ["Metformin", "Paracetamol", "Amoxicillin", "Cefixime", "Pantoprazole"]
    for drug in test_drugs:
        rxcui = get_rxcui(drug)
        props = get_rxnorm_properties(rxcui) if rxcui else {}
        print(f"{drug} -> RxCUI: {rxcui}, Name: {props.get('name')}, Synonyms: {props.get('synonym')}")
