using System.Diagnostics;
using System.Text.Json.Nodes;
using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using StringDeck.Services;
using Windows.ApplicationModel.DataTransfer;
using Windows.Storage;
using Windows.Storage.Pickers;

namespace StringDeck.Pages;

/// <summary>Files for the phone, the browser version, smart home, Twitch chat and add-ons.</summary>
public sealed partial class ExtrasPage : Page
{
    readonly AgentLink _link = AgentLink.Instance;
    bool _loading;
    string? _folder;

    public ExtrasPage()
    {
        InitializeComponent();
        Loaded += (_, _) => { _link.Reply += OnReply; _link.StateChanged += Load; Load(); Scroll.Focus(FocusState.Programmatic); };
        Unloaded += (_, _) => { _link.Reply -= OnReply; _link.StateChanged -= Load; };
    }

    void Load()
    {
        var live = _link.State == LinkState.Live;
        foreach (var c in new Control[] { SendButton, WebButton, HomeOn, HomeOff, ChatButton, LookButton, FolderButton }) c.IsEnabled = live;
        var address = WebAddress();
        WebCard.Description = address == null ? "For an iPhone or another PC on the same Wi-Fi."
            : $"For an iPhone or another PC on the same Wi-Fi: {address}  It asks for the pairing code once.";
        WebButton.IsEnabled = address != null;
        _loading = true;
        SendToCard.IsEnabled = _link.CanSendTo;
        SendToToggle.IsOn = _link.InSendTo;
        _loading = false;
        if (!live) return;
        _ = _link.Command("home");
        _ = _link.Command("plugins");
        // Asking to watch is how the channel is read; stop at once so nothing stays connected for this page.
        _ = _link.Command("chat_watch", new JsonObject { ["on"] = true });
        _ = _link.Command("chat_watch", new JsonObject { ["on"] = false });
    }

    string? WebAddress() => (_link.Welcome?["addresses"] as JsonArray)?.FirstOrDefault()?.ToString() is { Length: > 0 } ip ? $"http://{ip}:{_link.Port}" : null;

    void Say(string text, bool ok)
    {
        Bar.Severity = ok ? InfoBarSeverity.Success : InfoBarSeverity.Error;
        Bar.Message = text;
        Bar.IsOpen = true;
    }

    void OnReply(JsonObject msg)
    {
        switch (msg["type"]?.ToString())
        {
            case "result":
                var ok = msg["ok"]?.GetValue<bool>() == true;
                HomeOn.IsEnabled = _link.State == LinkState.Live;
                var text = msg["message"]?.ToString();
                if (msg["action"]?.ToString() is "send_files" or "home" or "home_set" or "chat_set" or "plugins" or "plugin_set" && !string.IsNullOrEmpty(text)) Say(text, ok);
                if (ok && msg["action"]?.ToString() == "home_set") { HomeToken.Password = ""; _ = _link.Command("home"); }
                break;
            case "home":
                var set = msg["set"]?.GetValue<bool>() == true;
                var n = (msg["items"] as JsonArray)?.Count ?? 0;
                HomeState.Text = !set ? "Not connected" : n == 0 ? "Connected" : $"Connected, {n} things to switch";
                HomeOff.Visibility = set ? Visibility.Visible : Visibility.Collapsed;
                break;
            case "chat":
                if (ChatBox.FocusState == FocusState.Unfocused) ChatBox.Text = msg["channel"]?.ToString() ?? "";
                break;
            case "plugins":
                if (msg["folder"]?.ToString() is { Length: > 0 } folder) _folder = folder;
                ShowAddOns(msg["items"] as JsonArray ?? new JsonArray());
                break;
        }
    }

    void ShowAddOns(JsonArray items)
    {
        AddOns.Children.Clear();
        foreach (var x in items.OfType<JsonObject>())
        {
            var file = x["file"]?.ToString() ?? "";
            var actions = string.Join(", ", (x["actions"] as JsonArray ?? new JsonArray()).Select(a => a?.ToString()));
            var toggle = new ToggleSwitch { IsOn = x["on"]?.GetValue<bool>() == true };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(toggle, x["name"]?.ToString() ?? file);
            toggle.Toggled += async (_, _) =>
            {
                if (_loading) return;
                if (toggle.IsOn && !await Trust(file))
                {
                    _loading = true;
                    toggle.IsOn = false;
                    _loading = false;
                    return;
                }
                _ = _link.Command("plugin_set", new JsonObject { ["file"] = file, ["on"] = toggle.IsOn });
            };
            AddOns.Children.Add(new SettingsCard
            {
                Header = x["name"]?.ToString() ?? file,
                Description = x["problem"]?.ToString() is { Length: > 0 } p ? p : actions.Length > 0 ? $"Keys can do: {actions}" : file,
                Content = toggle,
            });
        }
    }

    async Task<bool> Trust(string file) => await new ContentDialog
    {
        XamlRoot = XamlRoot,
        Title = $"Switch on {file}?",
        Content = "It is a program and can read, change and send anything you can on this PC. Switch it on only if you wrote it or trust who did.\n\nIf the file changes later, it goes off until you switch it on again.",
        PrimaryButtonText = "Switch on",
        CloseButtonText = "Cancel",
        DefaultButton = ContentDialogButton.Close,
    }.ShowAsync() == ContentDialogResult.Primary;

    // ---------- files

    void Send(IEnumerable<string> paths)
    {
        var list = new JsonArray(paths.Where(File.Exists).Select(p => (JsonNode)p).ToArray());
        if (list.Count == 0) Say("Folders can't be sent. Choose files, or zip the folder first.", false);
        else _ = _link.Command("send_files", new JsonObject { ["paths"] = list });
    }

    async void OnSend(object sender, RoutedEventArgs e)
    {
        var picker = new FileOpenPicker();
        picker.FileTypeFilter.Add("*");
        WinRT.Interop.InitializeWithWindow.Initialize(picker, WinRT.Interop.WindowNative.GetWindowHandle(App.Window));
        var files = await picker.PickMultipleFilesAsync();
        if (files.Count > 0) Send(files.Select(f => f.Path));
    }

    void OnDragOver(object sender, DragEventArgs e)
    {
        if (!e.DataView.Contains(StandardDataFormats.StorageItems) || _link.State != LinkState.Live) return;
        e.AcceptedOperation = DataPackageOperation.Copy;
        e.DragUIOverride.Caption = "Send to the phone";
    }

    async void OnDrop(object sender, DragEventArgs e)
    {
        if (!e.DataView.Contains(StandardDataFormats.StorageItems)) return;
        Send((await e.DataView.GetStorageItemsAsync()).Select(i => i.Path));
    }

    void OnSendTo(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        try { _link.InSendTo = SendToToggle.IsOn; }
        catch (Exception x) { Say($"Windows didn't allow that: {x.Message}", false); }
        _loading = true;
        SendToToggle.IsOn = _link.InSendTo;
        _loading = false;
    }

    // ---------- the rest

    void OnCopyWeb(object sender, RoutedEventArgs e)
    {
        var data = new DataPackage();
        data.SetText(WebAddress() ?? "");
        Clipboard.SetContent(data);
        Say("Address copied", true);
    }

    void OnHomeOn(object sender, RoutedEventArgs e)
    {
        if (HomeUrl.Text.Trim().Length == 0 || HomeToken.Password.Trim().Length == 0) { Say("Fill in the address and the token first.", false); return; }
        HomeOn.IsEnabled = false;
        _ = _link.Command("home_set", new JsonObject { ["url"] = HomeUrl.Text.Trim(), ["token"] = HomeToken.Password.Trim() });
    }

    void OnHomeOff(object sender, RoutedEventArgs e) => _ = _link.Command("home_set", new JsonObject { ["url"] = "" });

    void OnChat(object sender, RoutedEventArgs e) => _ = _link.Command("chat_set", new JsonObject { ["channel"] = ChatBox.Text.Trim() });

    void OnLookAgain(object sender, RoutedEventArgs e) => _ = _link.Command("plugins");

    void OnFolder(object sender, RoutedEventArgs e)
    {
        if (_folder == null) return;
        Directory.CreateDirectory(_folder);
        Process.Start(new ProcessStartInfo("explorer.exe", $"\"{_folder}\"") { UseShellExecute = true });
    }
}
