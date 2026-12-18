"""로컬 실제 API 검증. --ai는 외부 Upstage 호출 및 테스트 일정 저장을 수행한다."""
import argparse
import json
import os
from datetime import datetime
from zoneinfo import ZoneInfo
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import UUID

BASE = os.environ.get('BACKEND_URL', 'http://backend:8080')


def call(path, data=None, token=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    req = Request(BASE + path, data=json.dumps(data).encode() if data is not None else None, headers=headers)
    try:
        with urlopen(req, timeout=180) as response:
            body = json.load(response)
    except HTTPError as exc:
        raise RuntimeError(f'{path}: HTTP {exc.code}: {exc.read().decode()}') from None
    if body.get('success') is not True:
        raise RuntimeError(f'{path}: {body}')
    return body['data']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ai', action='store_true')
    parser.add_argument('--check-event', type=int, help='재시작 후 이전 테스트 일정과 항목 재조회')
    args = parser.parse_args()
    guest = call('/api/v1/guests', {'guestId': 'tryna-local-full-verification', 'deviceInfo': 'compose-verification'})
    token = guest['auth']['accessToken']
    now = datetime.now(ZoneInfo('Asia/Seoul'))
    today = now.date().isoformat()
    call(f'/api/v1/calendars/main?year={now.year}&month={now.month}&selectedDate={today}', token=token)
    print('PASS: guest authentication, calendar', flush=True)
    if args.check_event:
        event = call(f'/api/v1/events/{args.check_event}', token=token)
        items = call(f"/api/v1/events/{args.check_event}/action-items?occurrenceDate={event['startDate']}", token=token)
        if not event['eventTitle'].startswith('[로컬 검증]') or not items.get('items'):
            raise RuntimeError('저장된 테스트 데이터 확인 실패')
        print(f'PASS: persisted event {args.check_event}, action-items: {json.dumps(items, ensure_ascii=False)}', flush=True)
        return
    title = '다음주 금요일 오후 3시 팀플 회의'
    preview = call('/api/v1/events/parse', {'eventTitle': title, 'draftRevision': 1, 'selectedDate': today}, token)
    if not preview.get('tempEventId') or preview.get('startTime') != '15:00:00':
        raise RuntimeError(f'파싱 검증 실패: {preview}')
    print('PASS: Spring -> Brain parsing', flush=True)
    if not args.ai:
        return
    payload = {
        'tempEventId': preview['tempEventId'], 'draftRevision': 1,
        'originalText': title,
        'eventTitle': preview['eventTitle'], 'sourceType': 'USER_NATURAL_LANGUAGE',
        'startDateCandidate': preview['startDate'], 'startTimeCandidate': preview['startTime'],
        'startDateSource': preview['dateSource'], 'embeddingWords': preview['toEmbedding'],
    }
    result = call('/api/v1/recommendations', payload, token)
    if result.get('suggestionStatus') != 'READY' or not result.get('suggestions') or result.get('errorCode'):
        raise RuntimeError(f'실제 추천 검증 실패: {result}')
    suggestions = result['suggestions']
    candidate_ids = {UUID(suggestion['candidateId']) for suggestion in suggestions}
    if len(suggestions) > 4 or len(candidate_ids) != len(suggestions):
        raise RuntimeError('V3 추천 후보 식별자 또는 개수 검증 실패')
    print('PASS: real AI recommendations: ' + json.dumps(suggestions, ensure_ascii=False), flush=True)
    day = preview['startDate']
    items, feedback = [], []
    for suggestion in suggestions:
        items.append({
            'title': suggestion['displayText'], 'itemType': suggestion['itemType'],
            'occurrenceDate': day, 'displayDate': suggestion.get('displayDate'),
            'offsetDays': suggestion.get('offsetDays'), 'createdBy': 'SYSTEM',
            'sourceTemplateId': suggestion['sourceCode'],
        })
        feedback.append({'sourceTemplateId': suggestion['sourceCode'], 'actionType': 'SELECTED', 'originalTitle': suggestion['displayText']})
    saved = call('/api/v1/events', {
        'eventTitle': '[로컬 검증] 팀플 회의', 'description': '실제 AI 추천 저장 검증',
        'startDate': day, 'startTime': '15:00', 'endDate': day, 'endTime': '16:00',
        'isAllDay': False, 'isRecurring': False,
        'actionItems': {'items': items, 'feedbackLogs': feedback},
    }, token)
    event_id = saved['eventId']
    if len(saved['savedActionItems']) != len(items):
        raise RuntimeError('추천 항목 저장 수 불일치')
    detail = call(f'/api/v1/events/{event_id}', token=token)
    if detail['eventTitle'] != '[로컬 검증] 팀플 회의':
        raise RuntimeError('일정 재조회 실패')
    fetched = call(f'/api/v1/events/{event_id}/action-items?occurrenceDate={day}', token=token)
    if sorted(i['title'] for i in fetched['items']) != sorted(i['title'] for i in items):
        raise RuntimeError('저장된 추천 항목 재조회 결과 불일치')
    print(f'PASS: event and {len(items)} action items saved/retrieved; eventId={event_id}', flush=True)


if __name__ == '__main__':
    main()
