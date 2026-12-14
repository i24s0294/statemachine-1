param(
    [string]$BaseUrl = "http://localhost:8080"
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Step([string]$title) {
    Write-Host ""
    Write-Host "== $title" -ForegroundColor Cyan
}

function Get-Schema {
    Invoke-RestMethod -Uri "$BaseUrl/api/schema"
}

function New-Process {
    (Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/processes").process
}

function Send-Event([string]$id, [string]$event) {
    Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/processes/$id/events" `
        -ContentType "application/json; charset=utf-8" `
        -Body ([System.Text.Encoding]::UTF8.GetBytes("{""event"":""$event""}"))
}

function Send-BadEvent([string]$id, [string]$event) {
    try {
        Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/processes/$id/events" `
            -ContentType "application/json; charset=utf-8" `
            -Body ([System.Text.Encoding]::UTF8.GetBytes("{""event"":""$event""}")) | Out-Null
        [pscustomobject]@{ status = 200; error = "событие принято" }
    } catch {
        $message = $_.ErrorDetails.Message
        $payload = if ($message) { $message | ConvertFrom-Json } else { $null }
        [pscustomobject]@{
            status = [int]$_.Exception.Response.StatusCode
            error  = if ($payload) { $payload.error } else { $_.Exception.Message }
        }
    }
}

function Describe-Process($p, [string]$label) {
    $events = ($p.events.PSObject.Properties | ForEach-Object { "$($_.Name) -> $($_.Value)" }) -join ", "
    "{0}: {1}, схема v{2} ({3}), переходов {4}, события: {5}" -f `
        $label, $p.id, $p.schemaVersion, $p.schemaName, $p.steps, $events
}

function Describe-Schema($s) {
    $states = $s.states -join ", "
    $rows = foreach ($state in $s.transitions.PSObject.Properties) {
        foreach ($event in $state.Value.PSObject.Properties) {
            "$($state.Name):$($event.Name):$($event.Value)"
        }
    }
    "схема v{0} ({1}), состояния: {2}; переходы: {3}" -f $s.version, $s.name, $states, ($rows -join "  ")
}

Write-Host "Демонстрация: запуск, работа процесса, смена схемы (душитель)" -ForegroundColor White
Write-Host "Сервер: $BaseUrl"

Step "1. Что загружено на сервере"
$schema = (Get-Schema).schema
if ($schema.name -ne "schema.txt") {
    $schema = (Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/schema/reload" `
        -ContentType "application/json" -Body '{"path":"schema.txt"}').schema
    "(сервер был на другой схеме — переключил на schema.txt)"
}
Describe-Schema $schema

Step "2. Клиент A создаёт процесс по актуальной схеме"
$sessionA = New-Process
Describe-Process $sessionA "A"

Step "3. A отправляет login"
$step = Send-Event $sessionA.id "login"
"принято: {0} -> {1}" -f $step.from, $step.to
Describe-Process $step.process "A"

Step "4. На сервер загружают новую схему schema-v2.txt"
$reloaded = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/schema/reload" `
    -ContentType "application/json" -Body '{"path":"schema-v2.txt"}'
Describe-Schema $reloaded.schema

Step "5. Старая сессия A после перезагрузки схемы"
Describe-Process (Invoke-RestMethod -Uri "$BaseUrl/api/processes/$($sessionA.id)").process "A"

Step "6. A продолжает работать по своей схеме v$($sessionA.schemaVersion): show"
$step = Send-Event $sessionA.id "show"
"принято: {0} -> {1} (self-loop из схемы v{2})" -f $step.from, $step.to, $sessionA.schemaVersion
Describe-Process $step.process "A"

Step "7. A отправляет input — этого события в схеме v$($sessionA.schemaVersion) нет"
$bad = Send-BadEvent $sessionA.id "input"
"HTTP {0}: {1}" -f $bad.status, $bad.error
Describe-Process (Invoke-RestMethod -Uri "$BaseUrl/api/processes/$($sessionA.id)").process "A"

Step "8. Клиент B создаёт процесс уже по новой схеме"
$sessionB = New-Process
Describe-Process $sessionB "B"

Step "9. B отправляет login, затем show"
$step = Send-Event $sessionB.id "login"
"принято: {0} -> {1}" -f $step.from, $step.to
Describe-Process $step.process "B"
$step = Send-Event $sessionB.id "show"
"принято: {0} -> {1}" -f $step.from, $step.to
Describe-Process $step.process "B"

Write-Host ""
Write-Host ("Итог: A остался на v{0} и живёт по её переходам, B создан на v{1}." -f $sessionA.schemaVersion, $sessionB.schemaVersion) -ForegroundColor Green
