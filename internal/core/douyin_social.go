package core

import (
	"net/http"
	"strings"

	"douyin/internal/dy"
)

// DouyinChatMsg is one recent message in a Douyin conversation.
type DouyinChatMsg struct {
	Mine         bool   `json:"mine"`
	Tip          bool   `json:"tip"`
	SenderName   string `json:"senderName"`
	SenderAvatar string `json:"senderAvatar"`
	Text         string `json:"text"`
	TimeText     string `json:"timeText"`
	ShareVideoID string `json:"shareVideoId"`
	ShareTitle   string `json:"shareTitle"`
	ShareCover   string `json:"shareCover"`
	StickerURL   string `json:"stickerUrl"`
}

// DouyinComment carries a comment's text, commenter info, and any attached images/stickers.
type DouyinComment struct {
	ID         string   `json:"id"`
	Author     string   `json:"author"`
	AuthorID   string   `json:"authorId"`
	Avatar     string   `json:"avatar"`
	Text       string   `json:"text"`
	TimeText   string   `json:"timeText"`
	LikeCount  int64    `json:"likeCount"`
	ReplyCount int64    `json:"replyCount"`
	Liked      bool     `json:"liked"`
	Pics       []string `json:"pics"`
}

// DouyinChat is one friend or group conversation in Douyin's 消息 -> 聊天 tab.
type DouyinChat struct {
	ID          string          `json:"id"`
	Group       bool            `json:"group"`
	PeerID      string          `json:"peerId"`
	PeerName    string          `json:"peerName"`
	PeerAvatar  string          `json:"peerAvatar"`
	LastText    string          `json:"lastText"`
	LastTime    string          `json:"lastTime"`
	Messages    []DouyinChatMsg `json:"messages"`
}

// DouyinShareFriend is an account or group chat offered in Douyin's native share panel.
type DouyinShareFriend struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	Avatar string `json:"avatar"`
	Group  bool   `json:"group"`
}

// DouyinProfile is an author's profile header plus their first page of works.
type DouyinProfile struct {
	SecUID       string      `json:"secUid"`
	Name         string      `json:"name"`
	Avatar       string      `json:"avatar"`
	Signature    string      `json:"signature"`
	Handle       string      `json:"handle"`
	Place        string      `json:"place"`
	Followers    int         `json:"followers"`
	Following    int         `json:"following"`
	Liked        int         `json:"liked"`
	Works        int         `json:"works"`
	FollowStatus int         `json:"followStatus"`
	Posts        []MediaCard `json:"posts"`
}

// DouyinFolder is one of the user's real Douyin cloud collection folders.
type DouyinFolder struct {
	ID    string `json:"id"`
	Name  string `json:"name"`
	Cover string `json:"cover"`
}

func (c *Core) dyAdapter() (*dyMode, error) {
	a, err := c.modeLocked(ModeDouyin)
	if err != nil {
		return nil, err
	}
	dm, ok := a.(*dyMode)
	if !ok {
		return nil, ErrUnsupported("抖音模块不可用")
	}
	return dm, nil
}

// dyEmojis is GET /api/v1/douyin/emojis -> map of "[表情]" -> proxied image URL.
func (c *Core) dyEmojis(*http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	raw, err := dm.c.Emojis()
	if err != nil {
		return map[string]string{}, nil
	}
	out := make(map[string]string, len(raw))
	for k, u := range raw {
		if u != "" {
			out[k] = dm.e.ImageURL(ModeDouyin, u)
		}
	}
	return out, nil
}

// dyComments is GET /api/v1/douyin/comments?id=... returning comments with sticker/image URLs.
func (c *Core) dyComments(r *http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	id := strings.TrimSpace(r.URL.Query().Get("id"))
	if id == "" {
		return nil, errBadRequest("缺少视频 ID")
	}
	cs, err := dm.c.Comments(id)()
	if err != nil {
		return nil, dyErr(err)
	}
	out := make([]DouyinComment, 0, len(cs))
	for _, cm := range cs {
		when := ""
		if !cm.Time.IsZero() {
			when = cm.Time.Format("01-02")
		}
		pics := make([]string, 0, len(cm.Pics))
		for _, p := range cm.Pics {
			u := firstNonEmptyString(p.Thumb, p.Full())
			if u != "" {
				pics = append(pics, dm.e.ImageURL(ModeDouyin, u))
			}
		}
		out = append(out, DouyinComment{
			ID:         cm.ID,
			Author:     cm.Author,
			AuthorID:   cm.AuthorID,
			Avatar:     dm.e.ImageURL(ModeDouyin, cm.Avatar),
			Text:       cm.Text,
			TimeText:   joinNonEmpty(" · ", when, cm.Place),
			LikeCount:  int64(cm.Likes),
			ReplyCount: int64(cm.Replies),
			Liked:      cm.Liked,
			Pics:       pics,
		})
	}
	return out, nil
}

// dyPublishComment is POST /api/v1/douyin/comments {videoId, text, replyId}.
func (c *Core) dyPublishComment(r *http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后才能发表评论")
	}
	var body struct {
		VideoID string `json:"videoId"`
		Text    string `json:"text"`
		ReplyID string `json:"replyId"`
	}
	if err := decodeBody(r, &body); err != nil {
		return nil, err
	}
	cm, err := dm.c.PublishComment(dy.PublishCommentReq{
		VideoID: strings.TrimSpace(body.VideoID),
		Text:    strings.TrimSpace(body.Text),
		ReplyID: strings.TrimSpace(body.ReplyID),
	})
	if err != nil {
		return nil, dyErr(err)
	}
	when := "刚刚"
	if !cm.Time.IsZero() {
		when = cm.Time.Format("01-02")
	}
	return Comment{
		ID:         cm.ID,
		Author:     firstNonEmptyString(cm.Author, "我"),
		Avatar:     dm.e.ImageURL(ModeDouyin, cm.Avatar),
		Text:       firstNonEmptyString(cm.Text, strings.TrimSpace(body.Text)),
		TimeText:   joinNonEmpty(" · ", when, cm.Place),
		LikeCount:  int64(cm.Likes),
		ReplyCount: int64(cm.Replies),
	}, nil
}

// dyChats is GET /api/v1/douyin/chats.
func (c *Core) dyChats(*http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后查看私信与群聊")
	}
	raw, err := dm.c.Chats()
	if err != nil {
		return nil, dyErr(err)
	}
	out := make([]DouyinChat, 0, len(raw))
	for _, ch := range raw {
		msgs := make([]DouyinChatMsg, 0, len(ch.Msgs))
		for _, m := range ch.Msgs {
			tStr := ""
			if !m.Time.IsZero() {
				tStr = m.Time.Format("01-02 15:04")
			}
			stickerURL := ""
			if m.Sticker != nil && len(m.Sticker.URLs) > 0 {
				stickerURL = dm.e.ImageURL(ModeDouyin, m.Sticker.URLs[0])
			}
			msgs = append(msgs, DouyinChatMsg{
				Mine:         m.Mine,
				Tip:          m.Tip,
				SenderName:   m.Sender.Name,
				SenderAvatar: dm.e.ImageURL(ModeDouyin, m.Sender.Avatar),
				Text:         m.Text,
				TimeText:     tStr,
				ShareVideoID: m.Share.ID,
				ShareTitle:   m.Share.Title,
				ShareCover:   dm.e.ImageURL(ModeDouyin, m.Share.Cover),
				StickerURL:   stickerURL,
			})
		}
		lastText, lastTime := "", ""
		if len(msgs) > 0 {
			last := msgs[len(msgs)-1]
			lastText = firstNonEmptyString(last.Text, last.ShareTitle, "[分享作品]")
			lastTime = last.TimeText
		}
		out = append(out, DouyinChat{
			ID:         ch.ID,
			Group:      ch.Group,
			PeerID:     ch.Peer.ID,
			PeerName:   firstNonEmptyString(ch.Peer.Name, "抖音好友"),
			PeerAvatar: dm.e.ImageURL(ModeDouyin, ch.Peer.Avatar),
			LastText:   lastText,
			LastTime:   lastTime,
			Messages:   msgs,
		})
	}
	return out, nil
}

// dyShareFriends is GET /api/v1/douyin/share/friends.
func (c *Core) dyShareFriends(*http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后可分享给好友和群组")
	}
	list, err := dm.c.ShareFriends()
	if err != nil {
		return nil, dyErr(err)
	}
	out := make([]DouyinShareFriend, 0, len(list))
	for _, f := range list {
		out = append(out, DouyinShareFriend{
			ID:     f.ID,
			Name:   firstNonEmptyString(f.Name, "抖音好友"),
			Avatar: dm.e.ImageURL(ModeDouyin, f.Avatar),
			Group:  f.Group,
		})
	}
	return out, nil
}

// dyShareSend is POST /api/v1/douyin/share/send {videoId, targetId, targetName, group}.
func (c *Core) dyShareSend(r *http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后可分享给好友和群组")
	}
	var body struct {
		VideoID    string `json:"videoId"`
		TargetID   string `json:"targetId"`
		TargetName string `json:"targetName"`
		Group      bool   `json:"group"`
	}
	if err := decodeBody(r, &body); err != nil {
		return nil, err
	}
	v, err := dm.video(r.Context(), strings.TrimSpace(body.VideoID))
	if err != nil {
		return nil, dyErr(err)
	}
	target := dy.Sharee{
		ID:    strings.TrimSpace(body.TargetID),
		Name:  strings.TrimSpace(body.TargetName),
		Group: body.Group,
	}
	if err := dm.c.ShareTo(v, target, false); err != nil {
		return nil, dyErr(err)
	}
	return map[string]bool{"ok": true}, nil
}

// dyProfile is GET /api/v1/douyin/profile?secUid=...
func (c *Core) dyProfile(r *http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	secUID := strings.TrimSpace(r.URL.Query().Get("secUid"))
	if secUID == "" {
		return nil, errBadRequest("缺少作者 secUid")
	}
	u, err := dm.c.Profile(secUID)
	if err != nil {
		return nil, dyErr(err)
	}
	var posts []MediaCard
	if vs, perr := dm.c.Posts(secUID)(); perr == nil {
		posts = shortCardsFiltered(dm.e, ModeDouyin, dm.videos, vs, true, false)
	}
	if posts == nil {
		posts = []MediaCard{}
	}
	return DouyinProfile{
		SecUID:       firstNonEmptyString(u.ID, secUID),
		Name:         firstNonEmptyString(u.Name, "抖音创作者"),
		Avatar:       dm.e.ImageURL(ModeDouyin, u.Avatar),
		Signature:    u.Signature,
		Handle:       u.Handle,
		Place:        u.Place,
		Followers:    u.Followers,
		Following:    u.Following,
		Liked:        u.Liked,
		Works:        u.Works,
		FollowStatus: u.FollowStatus,
		Posts:        posts,
	}, nil
}

// dyFolders is GET /api/v1/douyin/folders returning the user's real Douyin cloud collection folders.
func (c *Core) dyFolders(*http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后查看真实收藏夹")
	}
	raw, err := dm.c.CollectFolders()
	if err != nil {
		return nil, dyErr(err)
	}
	out := make([]DouyinFolder, 0, len(raw))
	for _, f := range raw {
		cover := ""
		if len(f.Cover.URLs) > 0 {
			cover = dm.e.ImageURL(ModeDouyin, f.Cover.URLs[0])
		}
		out = append(out, DouyinFolder{ID: f.ID, Name: f.Name, Cover: cover})
	}
	return out, nil
}

// dyCreateFolder is POST /api/v1/douyin/folders {name}.
func (c *Core) dyCreateFolder(r *http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后才能新建收藏夹")
	}
	var body struct {
		Name string `json:"name"`
	}
	if err := decodeBody(r, &body); err != nil {
		return nil, err
	}
	name := strings.TrimSpace(body.Name)
	if name == "" {
		return nil, errBadRequest("请输入收藏夹名称")
	}
	f, err := dm.c.CreateCollectFolder(name, false)
	if err != nil {
		return nil, dyErr(err)
	}
	cover := ""
	if len(f.Cover.URLs) > 0 {
		cover = dm.e.ImageURL(ModeDouyin, f.Cover.URLs[0])
	}
	return DouyinFolder{ID: f.ID, Name: f.Name, Cover: cover}, nil
}

// dyPutInFolder is POST /api/v1/douyin/folders/put {videoId, folderId, folderName, selectedIds}.
func (c *Core) dyPutInFolder(r *http.Request) (any, error) {
	dm, err := c.dyAdapter()
	if err != nil {
		return nil, err
	}
	if !dm.signedIn() {
		return nil, ErrNeedLogin("登录抖音后才能收藏到收藏夹")
	}
	var body struct {
		VideoID     string   `json:"videoId"`
		FolderID    string   `json:"folderId"`
		FolderName  string   `json:"folderName"`
		SelectedIDs []string `json:"selectedIds"`
	}
	if err := decodeBody(r, &body); err != nil {
		return nil, err
	}
	vid := strings.TrimSpace(body.VideoID)
	fid := strings.TrimSpace(body.FolderID)
	if vid == "" || fid == "" {
		return nil, errBadRequest("缺少视频或收藏夹 ID")
	}
	// Ensure the video is saved in Douyin first before moving into a folder.
	_ = dm.c.SetSaved(vid, 0, true)
	sel := body.SelectedIDs
	if len(sel) == 0 {
		sel = []string{fid}
	}
	if err := dm.c.PutInCollectFolder(vid, dy.CollectFolder{ID: fid, Name: strings.TrimSpace(body.FolderName)}, sel); err != nil {
		return nil, dyErr(err)
	}
	return map[string]bool{"ok": true}, nil
}
