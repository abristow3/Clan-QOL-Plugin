package com.clanqol;

import com.clanqol.broadcasts.ClanCaIconMaintainer;
import com.clanqol.broadcasts.ClanRankPrefixer;
import com.clanqol.clanpanel.*;
import com.clanqol.clanpanel.ClanMemberListSorter;
import com.clanqol.utils.ClanCsvSync;
import com.clanqol.utils.ClanPlayerListRows;
import com.clanqol.utils.ClanSortToggleButton;
import com.clanqol.utils.HoveredClanMember;
import com.google.common.base.Strings;
import com.google.inject.Provides;
import java.awt.Color;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import javax.inject.Inject;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.ChatMessageType;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.Point;
import net.runelite.api.clan.ClanChannel;
import net.runelite.api.clan.ClanChannelMember;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuOpened;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetUtil;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ChatIconManager;
import net.runelite.client.game.chatbox.ChatboxPanelManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ColorUtil;
import net.runelite.client.util.Text;
import java.awt.image.BufferedImage;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.events.ConfigChanged;
import java.awt.Rectangle;
import java.util.function.Consumer;
import net.runelite.api.events.ClientTick;

@Slf4j
@PluginDescriptor(
		name = "Clan QOL",
		description = "Prepends clan rank icons to clan broadcast messages",
		tags = {"clan", "broadcast", "rank", "icon", "chat", "clanchat", "qol", "filtering", "filter", "notes"}
)
public class ClanQolPlugin extends Plugin
{
	private static final String ADD_NOTE = "Add Note";
	private static final String EDIT_NOTE = "Edit Note";
	private static final String NOTE_KEY_PREFIX = "note_";
	private static final int NOTE_CHARACTER_LIMIT = 128;
	private static final String NOTE_PROMPT_FORMAT = "%s's Notes<br>" +
			ColorUtil.prependColorTag("(Limit %s Characters)", new Color(0, 0, 170));

    private static final String ADD_FLAG = "Add Flag";
    private static final String EDIT_FLAG = "Edit Flag";
    private static final String FLAG_KEY_PREFIX = "flag_";
    private static final String FLAG_PROMPT_FORMAT = "%s's Country Code<br>" +
            ColorUtil.prependColorTag("(e.g. US, GB, GB-SCT, JP)", new Color(0, 0, 170));

    private static final String ADD_TIMEZONE = "Add Timezone";
    private static final String EDIT_TIMEZONE = "Edit Timezone";
    private static final String TIMEZONE_KEY_PREFIX = "timezone_";
    private static final String TIMEZONE_PROMPT_FORMAT = "%s's Timezone<br>" +
            ColorUtil.prependColorTag("(e.g. America/New_York, EST, +05:00)", new Color(0, 0, 170));

    private static final String SHOW_TIME_ALL = "Show Time for All";
    private static final String SHOW_FLAGS_ALL = "Show Flags for All";
    private static final String LOOKUP = "Lookup";

    private static final int CLAN_GROUP_ID = WidgetUtil.componentToInterface(InterfaceID.ClansSidepanel.PLAYERLIST);

	@Inject
	private Client client;
	@Inject
	private ClanQolConfig config;
	@Inject
	private ClientThread clientThread;
	@Inject
	private ChatIconManager chatIconManager;
	@Inject
	private ConfigManager configManager;
	@Inject
	private OverlayManager overlayManager;
	@Inject
	private ChatboxPanelManager chatboxPanelManager;
	@Inject
	private ClanNoteOverlay clanNoteOverlay;
    @Inject
    private ClanDisplayModeState displayModeState;
    @Inject
    private ClientToolbar clientToolbar;


    private ClanQolPanel clanQolPanel;
    private NavigationButton navButton;
    private boolean navButtonAdded;

	private ClanRankPrefixer clanRankPrefixer;
	private ClanPlayerListSorter clanPlayerListSorter;
	private ClanCaIconMaintainer clanCaIconMaintainer;

	// for clan player list widget
	private static final int SORT_BUTTON_Y = 33;
	private static final int WORLD_SORT_BUTTON_X = 140;
    private static final int FLAG_TIME_TOGGLE_X = 108;
	private static final int NAME_SORT_BUTTON_X = 40;
	private static final int RANK_SORT_BUTTON_X = 13;

	private ClanSortToggleButton worldSortButton;
	private ClanSortToggleButton nameSortButton;
	private ClanSortToggleButton rankSortButton;
	private ClanSortToggleButton flagTimeToggleButton;

	// for clan settings -> members widget
	private static final int MEMBER_LIST_HEADER_PARENT = InterfaceID.ClansMembers.HEADERCONTENTS;
	private static final int MEMBER_NAME_BUTTON_X = 78;    // left edge of the blank name header
	private static final int MEMBER_RANK_BUTTON_X = 168;  // HEADER1 RelativeX (164) + 4
	private static final int MEMBER_BUTTON_Y = 7;         // HEADER1 RelativeY (2) + (Height 18 - 8) / 2

	private ClanMemberListSorter memberListSorter;
	private ClanSortToggleButton memberNameSortButton;
	private ClanSortToggleButton memberRankSortButton;

	@Getter
	private HoveredClanMember hoveredClanMember = null;
    private Consumer<MenuEntry> hiscoreLookup;

	@Override
	protected void startUp() throws Exception
	{
		overlayManager.add(clanNoteOverlay);

		clanRankPrefixer = new ClanRankPrefixer(client, clientThread, chatIconManager);
		clanPlayerListSorter = new ClanPlayerListSorter(client, configManager);

		clanCaIconMaintainer = new ClanCaIconMaintainer(config, clanRankPrefixer);
		overlayManager.add(clanCaIconMaintainer);

		worldSortButton = new ClanSortToggleButton(client, clientThread,
				WORLD_SORT_BUTTON_X, SORT_BUTTON_Y,
				"Sort ascending", "Sort descending",
				() -> clanPlayerListSorter.getSortMode() == ClanPlayerListSorter.SortMode.WORLD_ASCENDING,
				clanPlayerListSorter::setAscending,
				clanPlayerListSorter::setDescending);
		worldSortButton.startUp();

		nameSortButton = new ClanSortToggleButton(client, clientThread,
				NAME_SORT_BUTTON_X, SORT_BUTTON_Y,
				"Sort A-Z", "Sort Z-A",
				() -> clanPlayerListSorter.getSortMode() == ClanPlayerListSorter.SortMode.NAME_ASCENDING,
				clanPlayerListSorter::setNameAscending,
				clanPlayerListSorter::setNameDescending);
		nameSortButton.startUp();

		rankSortButton = new ClanSortToggleButton(client, clientThread,
				RANK_SORT_BUTTON_X, SORT_BUTTON_Y,
				"Sort rank ascending", "Sort rank descending",
				() -> clanPlayerListSorter.getSortMode() == ClanPlayerListSorter.SortMode.RANK_THEN_SPRITE_ASCENDING,
				clanPlayerListSorter::setRankThenSpriteAscending,
				clanPlayerListSorter::setRankThenSpriteDescending);
		rankSortButton.startUp();

        flagTimeToggleButton = new ClanSortToggleButton(client, clientThread,
                FLAG_TIME_TOGGLE_X, SORT_BUTTON_Y,
                "Show flags", "Show timezones",
                () -> !displayModeState.isShowTimezones(),
                () -> displayModeState.setShowTimezones(false),
                () -> displayModeState.setShowTimezones(true));
        flagTimeToggleButton.startUp();

		memberListSorter = new ClanMemberListSorter(client, configManager);

		memberNameSortButton = new ClanSortToggleButton(client, clientThread,
				MEMBER_LIST_HEADER_PARENT, MEMBER_NAME_BUTTON_X, MEMBER_BUTTON_Y,
				"Sort A-Z", "Sort Z-A", null,
				() -> memberListSorter.getSortMode() == ClanMemberListSorter.SortMode.NONE, null,
				() -> memberListSorter.setSortMode(ClanMemberListSorter.SortMode.NONE),
				() -> memberListSorter.setSortMode(ClanMemberListSorter.SortMode.NAME_DESCENDING),
				null);
		memberNameSortButton.startUp();

		memberRankSortButton = new ClanSortToggleButton(client, clientThread,
				MEMBER_LIST_HEADER_PARENT, MEMBER_RANK_BUTTON_X, MEMBER_BUTTON_Y,
				"Sort highest rank first", "Sort lowest rank first", "Clear sort",
				() -> memberListSorter.getSortMode() == ClanMemberListSorter.SortMode.RANK_ASCENDING,
				() -> memberListSorter.getSortMode() == ClanMemberListSorter.SortMode.RANK_DESCENDING,
				() -> memberListSorter.setSortMode(ClanMemberListSorter.SortMode.RANK_ASCENDING),
				() -> memberListSorter.setSortMode(ClanMemberListSorter.SortMode.RANK_DESCENDING),
				() -> memberListSorter.setSortMode(ClanMemberListSorter.SortMode.NONE));
		memberRankSortButton.startUp();

		ClanCsvSync.syncField(configManager);

        clanQolPanel = injector.getInstance(ClanQolPanel.class);
        clanQolPanel.init();

        BufferedImage panelIcon = ImageUtil.loadImageResource(getClass(), "/clanqolnavicon.png");
        navButton = NavigationButton.builder()
                .tooltip("Clan QOL")
                .icon(panelIcon)
                .priority(config.menuPriority())
                .panel(clanQolPanel)
                .build();
        updateNavButton();
    }

	@Override
	protected void shutDown() throws Exception
	{
		overlayManager.remove(clanNoteOverlay);
		overlayManager.remove(clanCaIconMaintainer);

		clanRankPrefixer = null;
		clanCaIconMaintainer = null;

		clanPlayerListSorter.reset();
		clanPlayerListSorter = null;

		worldSortButton.reset();
		worldSortButton = null;

		nameSortButton.reset();
		nameSortButton = null;

		rankSortButton.reset();
		rankSortButton = null;

        flagTimeToggleButton.reset();
        flagTimeToggleButton = null;

		ClanMemberListSorter sorter = memberListSorter;
		clientThread.invoke(sorter::reset);
		memberListSorter = null;

		memberNameSortButton.reset();
		memberNameSortButton = null;

		memberRankSortButton.reset();
		memberRankSortButton = null;

		if (navButtonAdded)
        {
            clientToolbar.removeNavigation(navButton);
            navButtonAdded = false;
        }

        navButton = null;
        hiscoreLookup = null;
	}

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        if (!ClanQolConfig.CONFIG_GROUP.equals(event.getGroup()))
        {
            return;
        }

        // notes, flags and timezones are stored in this group
        clanNoteOverlay.invalidate();

        if ("hideSidePanelButton".equals(event.getKey()))
        {
            updateNavButton();
            return;
        }

        if (!ClanCsvSync.CSV_KEY.equals(event.getKey()))
        {
            return;
        }

        // blank or reset value means everything is deleted
        String csv = Strings.nullToEmpty(event.getNewValue());
        ClanCsvSync.Result result = ClanCsvSync.apply(configManager, csv, true);
        if (!result.errors.isEmpty())
        {
            log.warn("Clan QOL skipped invalid csv entries: {}", String.join("; ", result.errors));
        }

        ClanCsvSync.syncField(configManager);
    }

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (!config.enabled())
		{
			return;
		}
		clanRankPrefixer.onChatMessage(event);
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (!config.enabled())
		{
			return;
		}
		clanRankPrefixer.onGameTick(event);
		clanPlayerListSorter.onGameTick();

        // rematching rows once a tick in case names changed without the list being rebuilt
        clanNoteOverlay.invalidate();

		if (!config.hideClanMemberSortButtons()) {
			worldSortButton.onGameTick();
			nameSortButton.onGameTick();
			rankSortButton.onGameTick();
			flagTimeToggleButton.onGameTick();
		}
		else
		{
			worldSortButton.hideButton();
			nameSortButton.hideButton();
			rankSortButton.hideButton();
			flagTimeToggleButton.hideButton();
		}
	}

	@Subscribe
	public void onClientTick(ClientTick event)
	{
		captureHiscoreLookup(client.getMenu().getMenuEntries());

		if (!config.enabled())
		{
			return;
		}

		memberListSorter.onClientTick();

		if (!config.hideClanSettingsSortButtons()) {
			memberNameSortButton.onGameTick();
			memberRankSortButton.onGameTick();
		}
		else
		{
			memberNameSortButton.hideButton();
			memberRankSortButton.hideButton();
		}
	}

	@Subscribe
	public void onMenuOpened(MenuOpened event)
	{
        captureHiscoreLookup(event.getMenuEntries());

        String broadcastMember = resolveBroadcastMemberUnderMouse();
        if (broadcastMember != null)
        {
            client.getMenu().createMenuEntry(-1)
                    .setOption(LOOKUP)
                    .setType(MenuAction.RUNELITE)
                    .setTarget(ColorUtil.wrapWithColorTag(broadcastMember, Color.WHITE))
                    .onClick(e ->
                    {
                        if (hiscoreLookup == null)
                        {
                            client.addChatMessage(ChatMessageType.CONSOLE, "",
                                    ColorUtil.wrapWithColorTag("[Clan-QOL] Hover over or right-click any player in your friends list, clan list, or chat once, then try Lookup again.", Color.RED), null);
                            return;
                        }

                        hiscoreLookup.accept(e);
                    });
            return;
        }

		MenuEntry clanEntry = findClanMenuEntry(event.getMenuEntries());
		String target = clanEntry != null ? clanEntry.getTarget() : resolveClanMemberUnderMouse();

		if (target == null)
		{
			if (hoveredClanMember != null)
			{
				hoveredClanMember = null;
			}
			return;
		}

		// clan member names carry color tags same as friends do
		setHoveredClanMember(Text.toJagexName(Text.removeTags(target)));

			client.getMenu().createMenuEntry(-1)
					.setOption(hoveredClanMember == null || hoveredClanMember.getNote() == null ? ADD_NOTE : EDIT_NOTE)
					.setType(MenuAction.RUNELITE)
					.setTarget(target)
					.onClick(e ->
					{
						String sanitizedTarget = Text.toJagexName(Text.removeTags(e.getTarget()));
						String note = getClanMemberNote(sanitizedTarget);

						chatboxPanelManager.openTextInput(String.format(NOTE_PROMPT_FORMAT, sanitizedTarget, NOTE_CHARACTER_LIMIT))
								.value(Strings.nullToEmpty(note))
								.onDone((content) ->
								{
									if (content == null)
									{
										return;
									}

								content = Text.removeTags(content).trim();
								log.debug("Set clan note for '{}': '{}'", sanitizedTarget, content);
								setClanMemberNote(sanitizedTarget, content);
							}).build();
				});

		String existingFlagCode = getClanMemberFlag(Text.toJagexName(Text.removeTags(target)));

            client.getMenu().createMenuEntry(-1)
                    .setOption(existingFlagCode == null ? ADD_FLAG : EDIT_FLAG)
                    .setType(MenuAction.RUNELITE)
                    .setTarget(target)
                    .onClick(e ->
                    {
                        String sanitizedTarget = Text.toJagexName(Text.removeTags(e.getTarget()));
                        String currentCode = getClanMemberFlag(sanitizedTarget);

                        chatboxPanelManager.openTextInput(String.format(FLAG_PROMPT_FORMAT, sanitizedTarget))
                                .value(Strings.nullToEmpty(currentCode))
                                .onDone((content) ->
                                {
                                    if (content == null)
                                    {
                                        return;
                                    }

                                    String code = Text.removeTags(content).trim().toUpperCase();

                                    if (code.isEmpty())
                                    {
                                        log.debug("Cleared clan flag for '{}'", sanitizedTarget);
                                        setClanMemberFlag(sanitizedTarget, null);
                                        return;
                                    }

                                    if (!ClanCountryFlags.isValidCode(code))
                                    {
                                        clientThread.invoke(() -> client.addChatMessage(ChatMessageType.CONSOLE, "",
                                                ColorUtil.wrapWithColorTag("Invalid country code: " + code, Color.RED), null));
                                        return;
                                    }

								log.debug("Set clan flag for '{}': '{}'", sanitizedTarget, code);
								setClanMemberFlag(sanitizedTarget, code);
							}).build();
				});

        String existingTimezoneId = getClanMemberTimezone(Text.toJagexName(Text.removeTags(target)));

        client.getMenu().createMenuEntry(-1)
                .setOption(existingTimezoneId == null ? ADD_TIMEZONE : EDIT_TIMEZONE)
                .setType(MenuAction.RUNELITE)
                .setTarget(target)
                .onClick(e ->
                {
                    String sanitizedTarget = Text.toJagexName(Text.removeTags(e.getTarget()));
                    String currentTimezone = getClanMemberTimezone(sanitizedTarget);

                    chatboxPanelManager.openTextInput(String.format(TIMEZONE_PROMPT_FORMAT, sanitizedTarget))
                            .value(Strings.nullToEmpty(currentTimezone))
                            .onDone((content) ->
                            {
                                if (content == null)
                                {
                                    return;
                                }

                                String rawInput = Text.removeTags(content).trim();

                                if (rawInput.isEmpty())
                                {
                                    log.debug("Cleared clan timezone for '{}'", sanitizedTarget);
                                    setClanMemberTimezone(sanitizedTarget, null);
                                    return;
                                }

                                String normalized = ClanTimezones.normalize(rawInput);

                                if (normalized == null)
                                {
                                    clientThread.invoke(() -> client.addChatMessage(ChatMessageType.CONSOLE, "",
                                            ColorUtil.wrapWithColorTag("Invalid timezone: " + rawInput, Color.RED), null));
                                    return;
                                }

                                log.debug("Set clan timezone for '{}': '{}'", sanitizedTarget, normalized);
                                setClanMemberTimezone(sanitizedTarget, normalized);
                            }).build();
                });

        // mass toggle, also reachable via the header button
        boolean currentlyShowingTimezones = displayModeState.isShowTimezones();

        client.getMenu().createMenuEntry(-1)
                .setOption(currentlyShowingTimezones ? SHOW_FLAGS_ALL : SHOW_TIME_ALL)
                .setType(MenuAction.RUNELITE)
                .setTarget("")
                .onClick(e -> displayModeState.setShowTimezones(!currentlyShowingTimezones));
	}

	private static MenuEntry findClanMenuEntry(MenuEntry[] menuEntries)
	{
		for (MenuEntry entry : menuEntries)
		{
			int groupId = WidgetUtil.componentToInterface(entry.getParam1());
			if (groupId == CLAN_GROUP_ID)
			{
				return entry;
			}
		}

		return null;
	}

	private String resolveClanMemberUnderMouse()
	{
		ClanChannel clanChannel = client.getClanChannel();
		Widget playerList = client.getWidget(InterfaceID.ClansSidepanel.PLAYERLIST);
		if (clanChannel == null || playerList == null)
		{
			return null;
		}

		Widget[] children = playerList.getDynamicChildren();
		if (children == null || children.length == 0)
		{
			return null;
		}

		Map<String, ClanChannelMember> membersByName = ClanPlayerListRows.mapMembersByName(clanChannel);
		Map<Integer, List<Widget>> rowsByIndex = ClanPlayerListRows.groupByRow(children);
		Point mouse = client.getMouseCanvasPosition();

		for (List<Widget> rowWidgets : rowsByIndex.values())
		{
			if (!ClanPlayerListRows.isRowAtPoint(rowWidgets, mouse))
			{
				continue;
			}

			ClanChannelMember member = ClanPlayerListRows.findMember(rowWidgets, membersByName);
			if (member != null)
			{
				return member.getName();
			}
		}

		return null;
	}

	private void setClanMemberNote(String displayName, String note)
	{
		if (Strings.isNullOrEmpty(note))
		{
			configManager.unsetConfiguration(ClanQolConfig.CONFIG_GROUP, NOTE_KEY_PREFIX + displayName);
		}
		else
		{
			configManager.setConfiguration(ClanQolConfig.CONFIG_GROUP, NOTE_KEY_PREFIX + displayName, note);
		}

        ClanCsvSync.syncField(configManager);
	}

	@Nullable
	private String getClanMemberNote(String displayName)
	{
		return configManager.getConfiguration(ClanQolConfig.CONFIG_GROUP, NOTE_KEY_PREFIX + displayName);
	}

    private void setClanMemberFlag(String displayName, @Nullable String countryCode)
    {
        if (Strings.isNullOrEmpty(countryCode))
        {
            configManager.unsetConfiguration(ClanQolConfig.CONFIG_GROUP, FLAG_KEY_PREFIX + displayName);
        }
        else
        {
            configManager.setConfiguration(ClanQolConfig.CONFIG_GROUP, FLAG_KEY_PREFIX + displayName, countryCode);
        }

        ClanCsvSync.syncField(configManager);
    }

    @Nullable
    private String getClanMemberFlag(String displayName)
    {
        return configManager.getConfiguration(ClanQolConfig.CONFIG_GROUP, FLAG_KEY_PREFIX + displayName);
    }

    private void setClanMemberTimezone(String displayName, @Nullable String zoneId)
    {
        if (Strings.isNullOrEmpty(zoneId))
        {
            configManager.unsetConfiguration(ClanQolConfig.CONFIG_GROUP, TIMEZONE_KEY_PREFIX + displayName);
        }
        else
        {
            configManager.setConfiguration(ClanQolConfig.CONFIG_GROUP, TIMEZONE_KEY_PREFIX + displayName, zoneId);
        }

        ClanCsvSync.syncField(configManager);
    }

    @Nullable
    private String getClanMemberTimezone(String displayName)
    {
        return configManager.getConfiguration(ClanQolConfig.CONFIG_GROUP, TIMEZONE_KEY_PREFIX + displayName);
    }

    private void setHoveredClanMember(String displayName)
    {
        hoveredClanMember = null;

		if (!config.showNoteTooltip() || Strings.isNullOrEmpty(displayName))
		{
			return;
		}

		String note = getClanMemberNote(displayName);
		if (note != null)
		{
			hoveredClanMember = new HoveredClanMember(displayName, note);
		}
	}

    private void updateNavButton()
    {
        if (navButton == null)
        {
            return;
        }

        boolean hide = config.hideSidePanelButton();
        if (hide && navButtonAdded)
        {
            clientToolbar.removeNavigation(navButton);
            navButtonAdded = false;
        }
        else if (!hide && !navButtonAdded)
        {
            clientToolbar.addNavigation(navButton);
            navButtonAdded = true;
        }
    }

    // the member of the broadcast line under the mouse only while the mouse is inside visible chat area
    private String resolveBroadcastMemberUnderMouse()
    {
        if (!config.enabled() || clanRankPrefixer == null)
        {
            return null;
        }

        Widget scrollArea = client.getWidget(InterfaceID.Chatbox.SCROLLAREA);
		if (scrollArea == null || scrollArea.isHidden())
        {
            return null;
        }

		Point mouse = client.getMouseCanvasPosition();
		Rectangle viewport = scrollArea.getBounds();
		if (viewport == null || !viewport.contains(mouse.getX(), mouse.getY()))
		{
			return null;
		}

		Widget[] lines = scrollArea.getDynamicChildren();
		if (lines == null)
		{
			return null;
		}

        for (Widget line : lines)
        {
            if (line == null || line.isHidden() || line.getText() == null || line.getText().isEmpty())
            {
                continue;
            }

            Rectangle bounds = line.getBounds();
            if (bounds != null && bounds.contains(mouse.getX(), mouse.getY()))
            {
                return clanRankPrefixer.findBroadcastMember(Text.toJagexName(Text.removeTags(line.getText())));
            }
        }

        return null;
    }

    private void captureHiscoreLookup(MenuEntry[] entries)
    {
        for (MenuEntry entry : entries)
        {
            Consumer<MenuEntry> callback = entry.onClick();
            if (entry.getType() == MenuAction.RUNELITE && LOOKUP.equals(entry.getOption()) && callback != null
                    && callback.getClass().getName().startsWith("net.runelite.client.plugins.hiscore."))
            {
                hiscoreLookup = callback;
            }
        }
    }

	@Provides
	ClanQolConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ClanQolConfig.class);
	}
}