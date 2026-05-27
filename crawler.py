import json

data = []
with open('train_final.jsonl', 'r', encoding='utf-8') as f:
    for line in f:
        data.append(json.loads(line))

sources = ['contract', 'real_estate_case', 'lawqa']
for src in sources:
    print(f'========== {src} ==========')
    sample = next((d for d in data if d.get('source') == src), None)
    if sample:
        print('[instruction]')
        print(sample['instruction'])
        print('\n[input]')
        print(sample['input'][:300])
        print('\n[output]')
        print(sample['output'][:500])
    print()