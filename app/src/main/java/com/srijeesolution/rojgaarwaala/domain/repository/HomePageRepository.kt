package com.srijeesolution.rojgaarwaala.domain.repository

import com.srijeesolution.rojgaarwaala.data.remote.model.HomePagBaseApiModel
import com.srijeesolution.rojgaarwaala.data.remote.model.VideoLikeApiModel
import com.srijeesolution.rojgaarwaala.data.remote.model.VideoDetailsResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.JobListResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.CategoryVideosResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.TopVideosListResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.ImageListResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.ImagesApiResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.StoriesResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.ActiveStoriesResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.StoryLikeApiModel
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import kotlinx.coroutines.flow.Flow
import okhttp3.MultipartBody

interface HomePageRepository {
    fun onLoginUser(email: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun onRegisterData(email: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun sendOtp(request: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun verifyOtp(request: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun onLogoutData(): Flow<ApiResult<HomePagBaseApiModel>>
    fun getHomePageData(searchTerm:String): Flow<ApiResult<HomePagBaseApiModel>>
    fun getProfileData(): Flow<ApiResult<HomePagBaseApiModel>>
    fun updateProfileLiveData(data: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun updateProfileMultipart(
        name: String,
        mobile: String,
        email: String,
        city: String,
        state: String,
        pincode: String,
        district: String,
        colony: String,
        preferredJobCategory: String,
        resumePart: MultipartBody.Part?,
        address: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        preferredJobCategories: String? = null,
    ): Flow<ApiResult<HomePagBaseApiModel>>
    fun onSubmitJob(data: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun onSubmitJobWithFiles(
        jobTitle: String,
        jobDescription: String,
        jobCategory: String,
        jobResponsibility: String,
        pdfFile: MultipartBody.Part?,
        imageFile: MultipartBody.Part?,
        logoFile: MultipartBody.Part?,
        locations: List<String> = emptyList(),
        latitude: Double? = null,
        longitude: Double? = null,
        radiusKm: Int? = null,
    ): Flow<ApiResult<HomePagBaseApiModel>>
    fun getCategoriesData(): Flow<ApiResult<HomePagBaseApiModel>>
    fun getCityList(): Flow<ApiResult<HomePagBaseApiModel>>
    fun getVideoDetails(id: Int): Flow<ApiResult<VideoDetailsResponse>>
    fun getJobList(): Flow<ApiResult<JobListResponse>>
    fun getCategoryVideos(id: Int, page: Int = 1, perPage: Int = 20): Flow<ApiResult<CategoryVideosResponse>>
    fun getTopVideos(page: Int = 1, perPage: Int = 20): Flow<ApiResult<TopVideosListResponse>>

    fun getReels(
        seed: String,
        categoryId: Int?,
        page: Int,
        perPage: Int = 10,
    ): Flow<ApiResult<com.srijeesolution.rojgaarwaala.data.remote.model.ReelsResponse>>
    fun likeVideo(videoId: Int): Flow<ApiResult<VideoLikeApiModel>>
    fun unlikeVideo(videoId: Int): Flow<ApiResult<VideoLikeApiModel>>
    fun removeVideoReaction(videoId: Int): Flow<ApiResult<VideoLikeApiModel>>
    fun incrementVideoView(videoId: Int): Flow<ApiResult<HomePagBaseApiModel>>
    fun deleteJob(id: Int): Flow<ApiResult<HomePagBaseApiModel>>
    fun updateJob(id: Int, data: HashMap<String, String>): Flow<ApiResult<HomePagBaseApiModel>>
    fun getScheduledImagesGrouped(): Flow<ApiResult<ImagesApiResponse>>
    fun getScheduledImages(
        lat: Double? = null,
        lng: Double? = null,
        radiusKm: Int? = null,
        page: Int? = null,
        perPage: Int? = null,
        sort: String? = null,
        title: String? = null,
        perCategory: Int? = null,
    ): Flow<ApiResult<ImageListResponse>>
    fun getNearbyScheduledImages(
        lat: Double? = null,
        lng: Double? = null,
        radiusKm: Int = 15,
        limit: Int = 2,
        allCategories: Boolean = false,
    ): Flow<ApiResult<com.srijeesolution.rojgaarwaala.data.remote.model.NearbyJobsResponse>>
    fun getJobAlerts(
        lat: Double? = null,
        lng: Double? = null,
        radiusKm: Int? = null,
    ): Flow<ApiResult<com.srijeesolution.rojgaarwaala.data.remote.model.NearbyJobsResponse>>
    fun getSectionStoriesGrouped(): Flow<ApiResult<StoriesResponse>>
    fun getActiveStories(deviceKey: String): Flow<ApiResult<ActiveStoriesResponse>>
    fun markStoryViewed(storyId: Int, deviceKey: String): Flow<ApiResult<StoriesResponse>>
    fun likeStory(storyId: Int): Flow<ApiResult<StoryLikeApiModel>>
    fun unlikeStory(storyId: Int): Flow<ApiResult<StoryLikeApiModel>>
    fun getStoryLikeStatus(storyId: Int): Flow<ApiResult<StoryLikeApiModel>>
    fun updateJobWithFiles(
        id: Int,
        jobTitle: String,
        jobDescription: String,
        jobCategory: String,
        jobResponsibility: String,
        pdfFile: MultipartBody.Part?,
        imageFile: MultipartBody.Part?,
        logoFile: MultipartBody.Part?,
        locations: List<String> = emptyList(),
        latitude: Double? = null,
        longitude: Double? = null,
        radiusKm: Int? = null,
    ): Flow<ApiResult<HomePagBaseApiModel>>
}