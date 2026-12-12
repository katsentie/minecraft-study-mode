# Study Mode voice answers: Windows speech recognition on the default microphone.
# The game writes one line per listen:  LISTEN<tab>seconds<tab>phrase<tab>phrase...
# and reads back:  READY | ERROR <why> | HEARD <confidence> <text> | NONE
# Only the phrases sent are listened for, so it can't hear anything else. Nothing is recorded or saved.
$ErrorActionPreference = 'Stop'
[Console]::InputEncoding = New-Object System.Text.UTF8Encoding $false
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding $false
try {
    Add-Type -AssemblyName System.Speech
    $culture = [System.Globalization.CultureInfo]::GetCultureInfo('en-US')
    $installed = [System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers() | Where-Object { $_.Culture.Name -eq 'en-US' } | Select-Object -First 1
    if ($installed) { $rec = New-Object System.Speech.Recognition.SpeechRecognitionEngine($installed) }
    else { $rec = New-Object System.Speech.Recognition.SpeechRecognitionEngine }
    $rec.SetInputToDefaultAudioDevice()
} catch {
    [Console]::Out.WriteLine('ERROR ' + $_.Exception.Message)
    [Console]::Out.Flush()
    exit 1
}
[Console]::Out.WriteLine('READY')
[Console]::Out.Flush()
while ($true) {
    $line = [Console]::In.ReadLine()
    if ($null -eq $line -or $line -eq 'QUIT') { break }
    $parts = $line.Split("`t")
    if ($parts[0] -ne 'LISTEN' -or $parts.Length -lt 3) { continue }
    $seconds = [double]::Parse($parts[1], [System.Globalization.CultureInfo]::InvariantCulture)
    $choices = New-Object System.Speech.Recognition.Choices
    $count = 0
    foreach ($p in $parts[2..($parts.Length - 1)]) {
        if ($p.Trim().Length -gt 0) { $choices.Add($p.Trim()); $count++ }
    }
    if ($count -eq 0) { [Console]::Out.WriteLine('NONE'); [Console]::Out.Flush(); continue }
    try {
        $builder = New-Object System.Speech.Recognition.GrammarBuilder
        $builder.Culture = $rec.RecognizerInfo.Culture
        $builder.Append($choices)
        $rec.UnloadAllGrammars()
        $rec.LoadGrammar((New-Object System.Speech.Recognition.Grammar($builder)))
        $result = $rec.Recognize([TimeSpan]::FromSeconds($seconds))
        if ($null -eq $result) { [Console]::Out.WriteLine('NONE') }
        else { [Console]::Out.WriteLine('HEARD ' + $result.Confidence.ToString([System.Globalization.CultureInfo]::InvariantCulture) + ' ' + $result.Text) }
    } catch {
        [Console]::Out.WriteLine('NONE')
    }
    [Console]::Out.Flush()
}
